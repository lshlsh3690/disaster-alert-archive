package com.disaster.alert.alertapi.domain.event.model;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.DynamicUpdate;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 재난 이벤트 — 시간 흐름에 따라 N개 재난문자가 누적된 사건 단위.
 *
 * <p>클러스터링 규칙: 후보 검색(7일 윈도우 + 지역 교집합) 안에서 코사인 유사도 최대 후보가
 * 임계값을 넘으면 기존 이벤트에 머지. 못 넘으면 신규 이벤트.
 *
 * <p>대표 정보({@link #primaryDisasterType}, {@link #primaryRegionCode}, {@link #primaryRegionName})
 * 는 모두 첫 알림 기준 캐시. 화면 표시용 제목({@link #eventTitle}) 자동 생성.
 *
 * <p><b>상태(active)는 저장하지 않고 파생 계산</b>한다. "사건 종료" 는 우리가 알 수 없는 값
 * (행안부가 종료 신호 안 줌)이라 status 컬럼+스케줄러로 박제하지 않는다. 대신 유형에서 1회
 * 산정한 {@link #cooldownHours} 만 저장하고, 조회 시 {@link #isActive(LocalDateTime)} 로
 * {@code now - lastAlertAt < cooldown} 을 계산한다. 머지로 lastAlertAt 이 갱신되면 자동으로
 * 다시 active 로 돌아온다.
 */
@Entity
@Table(name = "disaster_events")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Builder
@EntityListeners(AuditingEntityListener.class)
// 제목 승급은 native updateTitleIfEquals 로 하므로, 병합 때 엔티티가 전체 컬럼을 다시 쓰면 승급된 제목을
// 옛 값으로 덮을 수 있다 — 바뀐 컬럼(alert_count·last_alert_at)만 UPDATE 하게 한다.
@DynamicUpdate
public class DisasterEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;                     // 이벤트 고유 번호(자동 증가).

    @Column(name = "event_title", nullable = false, length = 200)
    private String eventTitle;           // 화면에 보이는 이벤트 제목. 예: "강릉시 산불", "태풍 종다리".

    @Column(name = "primary_disaster_type", length = 50)
    private String primaryDisasterType;  // 대표 재난 유형(첫 알림 기준). 유형이 없으면 "UNKNOWN".

    @Column(name = "primary_region_code", length = 20)
    private String primaryRegionCode;    // 대표 지역의 법정동 코드(첫 알림 기준).

    @Column(name = "primary_region_name", length = 100)
    private String primaryRegionName;    // 대표 지역 이름(첫 알림 기준). 제목에 쓰인다.

    @Column(name = "first_alert_at", nullable = false)
    private LocalDateTime firstAlertAt;  // 이벤트의 첫 알림 시각. 생성 후 바뀌지 않는다.

    @Column(name = "last_alert_at", nullable = false)
    private LocalDateTime lastAlertAt;   // 가장 최근 알림 시각. 병합될 때 더 늦은 시각일 때만 갱신되고, 진행 중 판정의 기준이다.

    @Column(name = "alert_count", nullable = false)
    private int alertCount;              // 이 이벤트에 묶인 알림 수. 병합될 때마다 1씩 늘고, 알림의 순번으로도 쓰인다.

    /** 유형별 cooldown 시간. 생성 시 1회 산정, 이후 불변. active 파생 판정 기준. */
    @Column(name = "cooldown_hours", nullable = false)
    private int cooldownHours;

    /**
     * 광역 브로드캐스트 이벤트 여부. 한 알림이 다수 시군구에 발송된 광역 경보로 만들어진 이벤트.
     * true 면 다른 알림의 머지 후보에서 제외해 transitive blob 을 방지.
     */
    @Column(name = "is_broadcast", nullable = false)
    private boolean broadcast;

    /**
     * 전국 예정 행사(수능·민방위훈련) 이벤트의 행사 종류 — 같은 행사 알림을 한 이벤트로 묶는 키.
     * 행사 이벤트가 아니면 null. 제목은 화면용이라 키로 쓰지 않는다.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "scheduled_event", length = 32)
    private NationalScheduledEvent scheduledEvent;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;     // 이벤트 행이 만들어진 시각(자동 기록). 알림 시각과는 다르다.

    /** 제목 생성 시 disaster_type 이 정보 부족하다고 간주하는 값 목록. */
    private static final java.util.Set<String> UNINFORMATIVE_TYPES =
            java.util.Set.of("기타", "UNKNOWN", "etc", "ETC");

    /** 본문 fallback 사용 시 잘라낼 최대 길이. */
    private static final int MESSAGE_PREVIEW_LEN = 30;

    /** 태풍 유형 라벨 — 전국 통합 이벤트의 제목/이름 추출 게이트에 쓰는 상수. */
    private static final String TYPHOON_TYPE = "태풍";

    /**
     * 태풍명 추출 — "제N호 태풍 종다리" / "태풍 「종다리」·(종다리)·'종다리'" 꼴에서 고유명만.
     * 괄호·따옴표 없는 "태풍 북상", "태풍 예비특보" 같은 일반어는 이름이 아니라 잡지 않는다(따옴표/제N호 게이트).
     */
    private static final Pattern TYPHOON_NAME = Pattern.compile(
            "제\\s*[0-9]+\\s*호\\s*태풍\\s*[\\[「『(‘'\"]?\\s*([가-힣]{2,4})"
                    + "|태풍\\s*[\\[「『(‘'\"]\\s*([가-힣]{2,4})");

    /**
     * 태풍 알림 본문에서 태풍명을 뽑는다. 태풍 유형이 아니거나 신뢰 패턴이 없으면 {@code null}.
     *
     * <p>전국 통합(GLOBAL_TYPE) 태풍 이벤트가 전부 "전국 태풍"으로 동일해 목록에서 구분 불가라,
     * 본문의 고유명(종다리·콩레이 등)으로 "태풍 {이름}" 제목을 만들기 위함. 첫 알림에 이름이 없을
     * 수 있어({@code "태풍 북상 예상"}) 머지 시점 갱신과 함께 쓴다.
     */
    public static String extractTyphoonName(String disasterType, String message) {
        if (!TYPHOON_TYPE.equals(disasterType) || message == null) {
            return null;
        }
        Matcher m = TYPHOON_NAME.matcher(message);
        if (!m.find()) {
            return null;
        }
        String name = m.group(1) != null ? m.group(1) : m.group(2);
        return trimTrailingParticle(name);
    }

    /** 4글자 이상에서 끝의 조사(의·은·는…)를 떼낸다 — "종다리의"→"종다리". 3글자 이름(콩레이)은 보존. */
    private static String trimTrailingParticle(String s) {
        if (s.length() >= 4 && "의은는이가을를과와에도로".indexOf(s.charAt(s.length() - 1)) >= 0) {
            return s.substring(0, s.length() - 1);
        }
        return s;
    }

    /** 전국 통합 태풍 이벤트의 이름 없는 기본 제목("전국 태풍") — 머지 시 이름으로 승급할 대상 판별용. */
    public static String genericGlobalTitle(String disasterType) {
        return "전국 " + disasterType;
    }

    /**
     * disaster_type 이 사건을 식별할 만큼 정보가 있는지.
     * null/blank/"기타" 류는 false — 제목 본문 fallback, broadcast 시도+유형 병합 제외에 사용.
     */
    public static boolean isInformativeType(String disasterType) {
        return disasterType != null
                && !disasterType.isBlank()
                && !UNINFORMATIVE_TYPES.contains(disasterType);
    }

    /**
     * 첫 알림 기준 신규 이벤트 생성용 팩토리.
     *
     * <p>제목 자동 생성 규칙:
     * <ul>
     *   <li>disaster_type 이 의미 있을 때: {@code "{지역명} {유형} ({yyyy-MM-dd})"}</li>
     *   <li>disaster_type 이 "기타"/null 등 정보 부족 시: {@code "{지역명} {본문앞30자} ({yyyy-MM-dd})"}</li>
     * </ul>
     *
     * <p>본문 fallback 으로 "교통사고 도시철도 1호선 운행지연" 같은 사건 특성이 제목에 드러남.
     * 나중에 LLM 요약 PR 에서 자연어 제목으로 업그레이드 가능.
     */
    public static DisasterEvent createFromFirstAlert(
            String disasterType,
            String regionCode,
            String regionName,
            String message,
            LocalDateTime alertAt,
            boolean broadcast
    ) {
        String safeRegion = regionName == null ? "지역미상" : regionName;

        // 날짜는 제목에 박지 않는다 — 생성 시점에 고정돼 갱신이 안 되기 때문.
        // 화면은 응답의 first_alert_at / last_alert_at(갱신됨)으로 날짜 라벨을 표시한다.
        String title;
        String typhoonName = extractTyphoonName(disasterType, message);
        if (typhoonName != null) {
            // 태풍은 고유명이 곧 식별자 — "태풍 종다리"(지역 무관). 첫 알림에 이름 없으면 머지 시 승급.
            title = TYPHOON_TYPE + " " + typhoonName;
        } else {
            // 유형 있으면 유형, '기타'면 본문에서 규칙으로 깔끔한 라벨 산출.
            String titleMiddle = isInformativeType(disasterType) ? disasterType : gitaTitleMiddle(message);
            title = String.format("%s %s", safeRegion, titleMiddle);
        }

        return DisasterEvent.builder()
                .eventTitle(title)
                .primaryDisasterType(disasterType == null ? "UNKNOWN" : disasterType)
                .primaryRegionCode(regionCode)
                .primaryRegionName(safeRegion)
                .firstAlertAt(alertAt)
                .lastAlertAt(alertAt)
                .alertCount(1)
                .cooldownHours(DisasterCooldown.hoursFor(disasterType))
                .broadcast(broadcast)
                .build();
    }

    /**
     * 제목을 지정한 값으로 바꾼다 — 전국 예정 행사 이벤트는 첫 알림 본문이 아니라 행사 제목
     * ("2027학년도 수능")으로 보여 주므로, 생성 직후 저장 전에 이 메서드로 정한다. 제목은 화면용이고
     * 같은 행사를 찾는 키는 {@link #markScheduledEvent} 의 행사 종류다.
     */
    public void retitle(String title) {
        this.eventTitle = title;
    }

    /**
     * 이 이벤트를 전국 예정 행사 이벤트로 표시한다 — 같은 행사 알림을 찾는 키({@code scheduled_event})를 정한다.
     */
    public void markScheduledEvent(NationalScheduledEvent scheduledEvent) {
        this.scheduledEvent = scheduledEvent;
    }

    /**
     * '기타' 유형의 제목 가운데말 — 본문에서 규칙으로 깔끔한 라벨을 만든다.
     * (유형명이 없어 본문 앞부분을 그대로 잘라 쓰면 문장 중간에서 끊겨 지저분하므로.)
     *
     * <p>실종 인물은 이름+나이로(동일인 식별 로직 재사용), 동물·안전안내는 키워드로 라벨링.
     * 어디에도 안 걸리는 자유서술만 기존처럼 본문 앞부분을 쓴다.
     */
    private static String gitaTitleMiddle(String message) {
        if (message == null || message.isBlank()) {
            return "기타";
        }
        // 1. 실종 인물 — "{이름}({나이}) 실종"
        if (MissingPersonIdentity.isPerson(message)) {
            return MissingPersonIdentity.name(message) + "(" + MissingPersonIdentity.age(message) + ") 실종";
        }
        // 2. 동물
        if (message.contains("멧돼지")) return "멧돼지 출몰";
        if (message.contains("들개")) return "들개 출몰";
        if (message.contains("늑대")) return "늑대 출몰";
        if (message.contains("탈출")) return "동물 탈출";
        if (message.contains("출몰")) return "동물 출몰";
        // 3. 안전안내
        if (message.contains("물놀이") || message.contains("계곡") || message.contains("해수욕")) return "물놀이 안전안내";
        if (message.contains("방류") || message.contains("수문")) return "댐 방류 안내";
        if (message.contains("단수") || message.contains("급수")) return "단수 안내";
        if (message.contains("풍선")) return "대남 풍선";   // 북한 오물/쓰레기 풍선
        // 4. 그 외 자유서술 — 본문 앞부분
        String trimmed = message.strip();
        return trimmed.length() > MESSAGE_PREVIEW_LEN
                ? trimmed.substring(0, MESSAGE_PREVIEW_LEN) + "..."
                : trimmed;
    }

    /**
     * 진행 중 여부 파생 계산 — 마지막 알림 후 cooldown 시간 이내면 true.
     *
     * @param now 기준 시각 (KST 주입). 보통 {@code LocalDateTime.now(ZoneId.of("Asia/Seoul"))}.
     */
    public boolean isActive(LocalDateTime now) {
        return lastAlertAt.isAfter(now.minusHours(cooldownHours));
    }

    /**
     * 알림 한 건이 이 이벤트에 병합될 때 이벤트 자신의 집계를 갱신하고, 그 알림의 순번을 돌려준다.
     *
     * <p>반환값은 올린 뒤의 {@link #alertCount} — 호출한 쪽이 이 값을 알림의
     * event_sequence_no 로 쓴다. 따로 COUNT 쿼리를 날리지 않아도 이벤트가 읽힌 시점의 건수가 곧 순번이다.
     *
     * @param alertAt 병합되는 알림의 시각
     */
    public int addAlert(LocalDateTime alertAt) {
        // 1) 건수는 항상 올린다 — 시각이 과거여도 이벤트에 든 알림은 늘어난 것이다.
        alertCount++;
        // 2) lastAlertAt 은 더 늦은 시각일 때만 당긴다 — 백필처럼 시간 역순으로 들어와도 뒤로 가지 않게.
        if (lastAlertAt == null || alertAt.isAfter(lastAlertAt)) {
            lastAlertAt = alertAt;
        }
        return alertCount;
    }
}
