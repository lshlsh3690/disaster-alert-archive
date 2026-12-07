package com.disaster.alert.alertapi.domain.event.service;

import com.disaster.alert.alertapi.domain.disasteralert.model.AlertKind;
import com.disaster.alert.alertapi.domain.disasteralert.model.DisasterAlert;
import com.disaster.alert.alertapi.domain.disasteralert.model.DisasterAlertRegion;
import com.disaster.alert.alertapi.domain.disasteralert.repository.DisasterAlertRepository;
import com.disaster.alert.alertapi.domain.event.model.AnimalIdentity;
import com.disaster.alert.alertapi.domain.event.model.DisasterCooldown;
import com.disaster.alert.alertapi.domain.event.model.DisasterEvent;
import com.disaster.alert.alertapi.domain.event.model.FireLocation;
import com.disaster.alert.alertapi.domain.event.model.MergeMethod;
import com.disaster.alert.alertapi.domain.event.model.MissingPersonIdentity;
import com.disaster.alert.alertapi.domain.event.model.NationalScheduledEvent;
import com.disaster.alert.alertapi.domain.event.repository.AlertEmbeddingRepository;
import com.disaster.alert.alertapi.domain.event.repository.DisasterEventRepository;
import com.disaster.alert.alertapi.domain.legaldistrict.model.LegalDistrict;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 이벤트 클러스터링 핵심 서비스.
 *
 * <p>흐름 (새 알림 1건):
 * <ol>
 *   <li>임베딩 서버(llama.cpp, Qwen3-Embedding-0.6B) → float[1024] 벡터</li>
 *   <li>disaster_alert.embedding_qwen3 UPDATE</li>
 *   <li>후보 이벤트 검색 (7일 윈도우 + 지역 교집합 + 코사인 최소)</li>
 *   <li>최소 거리 &le; merge-max-distance → 기존 이벤트 머지. 아니면 신규 이벤트.</li>
 * </ol>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class EventClusteringService {

    /**
     * 전국 예정 행사 이벤트에 이어 붙이는 시간 한도 — 마지막 알림 후 72시간. 예고(1~2일 전)부터 당일 문자까지
     * 한 행사로 이어지되, 제목이 같아도 한참 뒤 문자는 새 이벤트가 되게 끊는다.
     */
    private static final int NATIONAL_EVENT_WINDOW_HOURS = 72;

    /**
     * 알림 본문 앞에 붙이는 임베딩 지시문(파일 바이트를 다듬지 않고 UTF-8 로 읽은 것).
     * <p>예: 파일 "Instruct: …incident\nQuery: " + 본문 "산불 발생" → 서버 입력 "Instruct: …incident\nQuery: 산불 발생"
     * <p>과거 알림의 벡터도 같은 파일 + 본문으로 만들었으므로, 한 글자라도 다르면 저장된 벡터와 거리가 어긋난다.
     */
    private static final String EMBEDDING_INSTRUCTION = readEmbeddingInstruction();

    /** 알림 본문 → 벡터(1024차원) 변환(llama.cpp). 저장된 임베딩이 없을 때만 부른다. */
    private final EmbeddingModel embeddingModel;
    /** 클러스터링할 알림(유형·본문·지역·분류) 조회. */
    private final DisasterAlertRepository disasterAlertRepository;
    /** 이벤트 저장·병합 갱신과 후보 이벤트 검색(임베딩 거리·유형+시군구·광역 키). */
    private final DisasterEventRepository disasterEventRepository;
    /** disaster_alert.embedding_qwen3 컬럼 읽기·쓰기(JPA 엔티티에 매핑하지 않은 pgvector 컬럼). */
    private final AlertEmbeddingRepository alertEmbeddingRepository;
    /** 사고성 borderline 후보를 LLM 에 "같은 사건인가" 묻는 폴백 판정. */
    private final EventLLMDecisionService llmDecisionService;

    /** 후보 이벤트 검색 윈도우(시간) — 이벤트의 마지막 알림이 이 시간 이내여야 후보. 광역 키 조회에도 쓴다. */
    @Value("${clustering.candidate-time-window-hours:168}")
    private int candidateWindowHours;

    /** 한 알림이 이 수를 초과하는 시군구에 발송되면 광역 브로드캐스트로 보고 단독 이벤트 처리. */
    @Value("${clustering.max-region-span:10}")
    private int maxRegionSpan;

    /** 광역 알림이 이 수 이상 시도에 걸치면 '전국' 이벤트로 분류 (유형만 키). 미만이면 시도 광역. */
    @Value("${clustering.nationwide-sido-span:8}")
    private int nationwideSidoSpan;

    /** 실종 인물 신원 클러스터링 윈도우(시간). 같은 사람 재신고를 한 이벤트로 보는 간격. 기본 14일. */
    @Value("${clustering.person-window-hours:336}")
    private int personWindowHours;

    /**
     * 바로 병합하는 코사인 거리 상한. 임베딩 모델과 함께 바꾼다(application.yml 주석).
     * <p>예: 0.191 → 후보와의 거리가 0.191 이하면 LLM 없이 병합
     */
    @Value("${clustering.merge-max-distance:0.191}")
    private double configuredMergeMaxDistance = 0.191;

    /** LLM에게 다시 묻는 최대 거리(코사인). (mergeMaxDistance, ceil] 구간 후보만 LLM 에 묻는다. */
    @Value("${clustering.llm-fallback.distance-ceil:0.361}")
    private double llmFallbackDistanceCeil;

    /** LLM 폴백 적용 유형(쉼표 구분) — 특정 장소·시설의 일회성 사고만. 폭염·호우 등 기상특보 제외(과병합 방지). */
    @Value("${clustering.llm-fallback.accident-types:기타,화재,산불,붕괴,교통사고,교통통제,교통,환경오염사고,정전,통신,테러,지진,지진해일,수도}")
    private String accidentTypesCsv;

    /** 동물·비정형 키워드 — LLM 폴백에서 제외(cross-region 단계가 담당). cross-region 설정과 공유. */
    @Value("${clustering.cross-region.animal-keywords:탈출|출몰|멧돼지|들개|늑대}")
    private String animalKeywords;

    // 동물 경로(clusterAnimal) 설정 — 옛 별도 cross-region 패스의 설정 키·기본값을 그대로 쓴다.
    /** 동물 경로 후보 이벤트 윈도우(시간) — 알림 시각 기준 직전 이 시간 안에 시작·갱신된 이벤트만 후보. */
    @Value("${clustering.cross-region.candidate-window-hours:336}")
    private int crossRegionWindowHours;

    /** 동물 경로 후보 상한(LLM 에 보여 줄 후보 수). */
    @Value("${clustering.cross-region.top-k:5}")
    private int crossRegionTopK;

    /** 동물 경로 후보 유사도 하한 — 후보 거리 상한은 1 - 이 값. */
    @Value("${clustering.cross-region.similarity-floor:0.801}")
    private double crossRegionSimilarityFloor;

    /** 동물 이벤트 알림 수 상한 — 병합 후 이 수를 넘으면 붙이지 않는다(blob 방지). */
    @Value("${clustering.cross-region.span-cap-alerts:30}")
    private int crossRegionSpanCapAlerts;

    /** 동물 이벤트 시도 수 상한 — 이미 이 수 이상 시도에 걸친 이벤트에는 붙이지 않는다. */
    @Value("${clustering.cross-region.span-cap-sido:10}")
    private int crossRegionSpanCapSido;

    /** 전국 통합 유형(쉼표 구분) — 지역 무관 단일 사건. 태풍처럼 시군구 단위로 쪼개져도 하나로 묶는다. */
    @Value("${clustering.global-types:태풍}")
    private String globalTypesCsv;

    /** 전국 통합 유형의 머지 윈도우(시간). 같은 윈도우 안의 같은 유형이면 한 사건. 기본 7일(168h). */
    @Value("${clustering.global-window-hours:168}")
    private int globalWindowHours;

    /**
     * 지역 한정 유형(유형:윈도우시간 CSV) — 산불·산사태·홍수·호우처럼 유형+시군구가 곧 사건인 재난.
     * 태풍(global-types, 전국)과 달리 시군구 스코프. 윈도우는 유형별로 지정한다 — 산불·산사태·홍수 7일(168h)
     * (산불은 14일(336h)에서 줄임), 호우 72h(2026-11-11 추가, 근거는 application.yml 주석). 호우특보는 비사건으로
     * 앞단에서 빠지므로 매일 발령 체인이 생기지 않는다. 폭염·한파 등 계절 연속형은 넣지 말 것(sustained-types 담당).
     */
    @Value("${clustering.regional-types:산불:168,산사태:168,홍수:168,호우:72}")
    private String regionalTypesCsv;

    /** 같은 시군구에 이벤트가 없을 때 인접 시군구 이벤트에 병합을 허용하는 지역 한정 유형(쉼표 구분). 현재 산불. */
    @Value("${clustering.regional-adjacent-types:산불}")
    private String regionalAdjacentTypesCsv;

    /** 지역 한정 유형의 인접 시군구 병합 윈도우(시간) — 인접 이벤트의 마지막 알림이 이 시간 이내여야 병합. */
    @Value("${clustering.regional-adjacent-window-hours:24}")
    private int regionalAdjacentWindowHours;

    /** 지속형 유형(쉼표 구분) — "유형 + 시군구" 단위 하나의 이벤트로 이어 가는 유형. */
    @Value("${clustering.sustained-types:폭염,한파,대설,강풍,가축질병}")
    private String sustainedTypesCsv;

    /** 지속형 유형의 끊김 기준(시간) — 같은 유형+시군구의 마지막 알림 이후 이 시간이 지나면 새 이벤트. */
    @Value("${clustering.sustained-window-hours:168}")
    private int sustainedWindowHours;

    /** 사고성 유형의 인접 시군구 후보 조회 윈도우(시간) — 같은 시군구 윈도우보다 짧게. */
    @Value("${clustering.adjacent-window-hours:48}")
    private int adjacentWindowHours;

    /** 인접 시군구 병합 허용 이벤트 나이 상한(시간) — 후보 이벤트 첫 알림부터 새 알림까지. 인접 경로 전용. */
    @Value("${clustering.adjacent-max-event-age-hours:72}")
    private int adjacentMaxEventAgeHours;

    // 아래는 위 CSV·정규식 설정을 처음 쓸 때 한 번 파싱해 두는 캐시다(null 이면 아직 파싱 전).
    /** accidentTypesCsv 파싱 결과 — 사고성 유형 집합. */
    private Set<String> accidentTypes;
    /** animalKeywords 컴파일 결과 — 동물·비정형 알림 판별 정규식. */
    private Pattern animalPattern;
    /** globalTypesCsv 파싱 결과 — 전국 통합 유형 집합. */
    private Set<String> globalTypes;
    /** regionalTypesCsv 파싱 결과 — 지역 한정 유형 → 머지 윈도우(시간). */
    private Map<String, Integer> regionalTypeWindows;
    /** sustainedTypesCsv 파싱 결과 — 지속형 유형 집합. */
    private Set<String> sustainedTypes;

    /**
     * 신규 알림에 대해 임베딩 생성 + 클러스터링 수행.
     *
     * <p>alert/message 가 비어있으면 조용히 skip.
     * 외부 API 실패 시 예외 던지지 않음 — 수집 스케줄러의 다음 사이클이나 백필 도구로 복구.
     */
    @Transactional
    public void clusterNewAlert(Long alertId) {
        Optional<DisasterAlert> opt = disasterAlertRepository.findById(alertId);
        if (opt.isEmpty()) {
            log.warn("clusterNewAlert: alertId={} 조회 실패", alertId);
            return;
        }
        DisasterAlert alert = opt.get();
        // 이미 이벤트에 든 알림은 다시 묶지 않는다 — event_id 가 조용히 덮어써지는 것을 막는다(예전 매핑 표의 alert_id UNIQUE 대신).
        if (alert.getEventId() != null) {
            return;
        }
        if (alert.getMessage() == null || alert.getMessage().isBlank()) {
            log.warn("clusterNewAlert: alertId={} message 가 비어있음 — skip", alertId);
            return;
        }

        try {
            doCluster(alert);
        } catch (Exception e) {
            // 한 건 실패가 수집 사이클을 막지 않도록 여기서 잡음.
            log.error("clusterNewAlert: alertId={} 처리 중 오류 — skip", alertId, e);
        }
    }



    /**
     * 배치 임베딩 생성 + 저장 (클러스터링 X).
     *
     * <p>임베딩 서버는 한 요청에 여러 입력을 받으므로 묶어서 호출한다. 임베딩은 알림별 독립이라 배치 가능
     * (클러스터링은 순서 의존이라 별도 단계). 트랜잭션이 임베딩 호출 동안 열려 있으므로 묶음은 작게 둔다
     * (EventClusteringBackfillTool 의 EMBED_BATCH_SIZE).
     *
     * @return 저장한 건수
     */
    @Transactional
    public int storeEmbeddings(List<Long> alertIds, List<String> messages) {
        List<float[]> vectors = embed(messages);
        for (int i = 0; i < alertIds.size(); i++) {
            alertEmbeddingRepository.updateEmbedding(alertIds.get(i), toVectorText(vectors.get(i)));
        }
        return alertIds.size();
    }

    /**
     * 전국 예정 행사(수능·민방위훈련) 알림을 행사 하나의 전국 광역 이벤트로 묶는다.
     *
     * <p>사건·비사건 분류와 무관하게 유형(기타·민방공)과 본문 키워드로만 판정하고, LLM 은 쓰지 않는다 —
     * 행사 종류가 곧 키라 본문 유사도를 볼 이유가 없다. 임베딩은 병합·신규 판단이 끝난 뒤 저장만 한다(판단에는 안 씀).
     * 같은 행사는 이벤트 제목이 아니라 행사 종류 키({@code scheduled_event})로 찾는다 — 제목은 화면 값이라
     * 손으로 고쳐도 같은 행사로 찾혀야 하기 때문이다. {@code doCluster} 맨 앞에서 불리며 여기서 던진 예외는
     * {@code clusterNewAlert} 의 try/catch 가 alertId 와 함께 error 로그로 남기고 수집 사이클은 계속된다.
     *
     * @return 행사 알림으로 처리했으면 true(호출한 쪽은 더 클러스터링하지 않는다), 아니면 false
     */
    private boolean clusterNationalScheduledEvent(DisasterAlert alert) {
        // 1) 행사 문자인지 본다 — 아니면 원래 경로로 보낸다.
        Optional<NationalScheduledEvent> matched =
                NationalScheduledEvent.match(alert.getDisasterType(), alert.getMessage());
        if (matched.isEmpty()) {
            return false;
        }
        NationalScheduledEvent kind = matched.get();
        String title = kind.title(alert.getCreatedAt());
        // 2) 같은 행사 종류의 광역 이벤트를 72시간 안에서 찾는다. 예고(1~2일 전)부터 당일까지가 한 행사이고,
        //    연도는 키에 없지만 72시간이면 해마다 다음 행사와 저절로 갈린다. 제목이 아니라 종류로 찾는 이유는 제목이
        //    화면 값이라서다(손으로 고쳐도 찾혀야 한다). 윈도우는 이어 붙는 것을 막는 용도라 설정 키는 두지 않았다.
        Optional<DisasterEvent> target = disasterEventRepository.findLatestNationalScheduledEvent(
                kind.name(), alert.getCreatedAt().minusHours(NATIONAL_EVENT_WINDOW_HOURS),
                alert.getCreatedAt().plusHours(NATIONAL_EVENT_WINDOW_HOURS));
        if (target.isPresent()) {
            mergeIntoExisting(target.get().getId(), alert, null, MergeMethod.NATIONAL_EVENT);
            log.info("clusterNewAlert(전국 행사): alertId={} → event={} 병합('{}')", alert.getId(), target.get().getId(), title);
        } else {
            // 3) 없으면 전국 광역 이벤트를 새로 만든다 — 지역 이벤트로 두면 시군구가 따로 보낸 안내가 붙지 못한다.
            //    종류 키를 함께 달아야 다음 알림이 이 이벤트를 찾고, 일반 광역 병합 후보에서도 빠진다.
            createNewEvent(alert, null, "전국", true, title, kind);
            log.info("clusterNewAlert(전국 행사): alertId={} → 신규 전국 이벤트('{}')", alert.getId(), title);
        }
        // 4) 임베딩은 저장만 한다 — 위 판단에는 쓰지 않았다. 비워 두면 00:30 구조 검사가 "임베딩 없음"으로 세기 때문이고,
        //    행사 이벤트는 광역(is_broadcast=true)이라 다른 유형의 임베딩 후보 검색에 안 걸려 묶음 결과는 안 바뀐다.
        storeEmbeddingBestEffort(alert);
        return true;
    }

    /**
     * 경로 순서대로 판단하고 먼저 걸린 경로가 처리하면 끝낸다. 단계 번호는 CLUSTERING_CRITERIA.md 3절 표와 같다.
     * 여기서 던진 예외는 {@code clusterNewAlert} 의 try/catch 가 alertId 와 함께 error 로그로 남긴다.
     */
    private void doCluster(DisasterAlert alert) {
        // 0a. 전국 예정 행사(수능·민방위훈련)는 비사건 제외보다 앞에서 처리한다 — 행사 문자 대부분이 비사건으로 분류돼
        //     제외 뒤에 두면 전부 미배정으로 버려진다.
        if (clusterNationalScheduledEvent(alert)) {
            return;
        }

        // 0b. 비사건(ADVISORY)은 이벤트로 묶지 않기로 한 결정이라 임베딩·후보 검색·LLM 폴백보다 앞에서 끊는다.
        //     null(분류 실패·분류 도입 전 기존 알림)은 통과시킨다 — 분류 실패가 사건을 이벤트에서 빼면 안 된다.
        if (alert.getAlertKind() == AlertKind.ADVISORY) {
            log.info("clusterNewAlert: alertId={} 비사건(ADVISORY, type={}) — 클러스터링 제외", alert.getId(), alert.getDisasterType());
            return;
        }

        // 1. 실종 인물(기타 + 이름·나이)은 신원(이름+나이+키)으로만 클러스터링 — 시군구·임베딩 무관.
        //    같은 사람=한 이벤트(지역 옮겨도), 다른 사람=다른 이벤트(같은 시군구라도). broadcast 도 안 탐.
        if (clusterPerson(alert)) {
            return;
        }

        // 2. 동물 탈출·출몰(기타 + 종 식별) — 종 하드게이트 + 임베딩 후보 + LLM 판정을 판정 순간에 한 번에 처리.
        //     예전엔 일단 임베딩 경로로 이벤트를 만든 뒤 별도 cross-region 패스가 다시 합쳤다(이벤트가 두 번 바뀜).
        //     실종 인물처럼 유형 안에서 먼저 분기해 지역별로 갈린 이벤트가 생기지 않게 한다.
        if (clusterAnimal(alert)) {
            return;
        }

        // 3. 전국 통합 유형(태풍 등)은 지역·임베딩 무관하게 시간 윈도우로만 단일 이벤트에 묶는다.
        //     태풍 알림은 대부분 시군구 단위로 쪼개져 발송돼(span 게이트 미달) local 경로의 지역
        //     hard 필터에 막혀 시군구마다 이벤트가 생겼다. 유형 자체를 키로 써서 임베딩 전에 분기.
        if (clusterGlobalType(alert)) {
            return;
        }

        // 4. 지역 한정 유형(산불·산사태·홍수) — 유형+시군구가 곧 사건. 같은 시군구·같은 유형·유형별
        //     윈도우 안이면 임베딩 무관하게 단일 이벤트로 묶는다. 한 산불/호우 episode 가 같은 시군구에서
        //     며칠 burst 로 쏟아질 때 본문 텍스트가 갈려(바로 병합 거리 초과) 임베딩 경로가 한 사건을 수십 개로
        //     파편화하던 것을 차단. 태풍(GLOBAL_TYPE)과 같은 철학이되 전국이 아니라 시군구 스코프(blob 방지).
        if (clusterRegionalType(alert)) {
            return;
        }

        // 5. 지속형 유형(폭염·한파·대설·강풍·가축질병) — 같은 시군구·같은 유형의 발령이 끊김 없이
        //     이어지는 동안은 안내/특보·문장 유사도와 무관하게 하나의 이벤트. 임베딩·LLM 호출 전에 분기해
        //     비용도 들지 않는다. 시군구 1개는 키 병합, 2개 이상(다지역)은 지역 이벤트와 섞이지 않게
        //     곧바로 광역(broadcast) 경로로 보낸다(시군구 간 다리 방지). 사고성은 전파 허용이라 대상 아님.
        if (clusterSustainedType(alert)) {
            return;
        }

        // 6. 임베딩 경로. 6-1) 임베딩 확보 — 이미 저장돼 있으면 재사용(임베딩 서버 재호출 X), 없으면 생성 후 저장.
        //    덕분에 재클러스터링(임계값 튜닝)이 빠르다: 알림당 약 1.5초 걸리는 임베딩은 1회만.
        String embeddingText = ensureEmbedding(alert);

        // 6-2) 후보 이벤트 검색
        String[] regionCodes = extractRegionCodes(alert);
        if (regionCodes.length == 0) {
            // 지역 정보 없으면 후보 검색 불가 → 항상 신규 이벤트
            log.info("clusterNewAlert: alertId={} 지역 코드 없음 — 신규 이벤트 생성", alert.getId());
            createNewEvent(alert, null, null, false);
            return;
        }

        // 광역 브로드캐스트(다수 시군구 발송)는 local 이벤트와 안 섞음 — blob 다리 차단(규칙 1·2).
        // 단, 같은 시도+유형 broadcast 끼리는 묶어 "{시도} {유형}" 단일 사건으로 통합(파편 방지).
        int sigunguSpan = distinctSigunguCount(regionCodes);
        if (sigunguSpan > maxRegionSpan) {
            clusterBroadcast(alert, regionCodes, sigunguSpan);
            return;
        }

        LocalDateTime since = alert.getCreatedAt().minusHours(candidateWindowHours);
        // 후보는 이미 지역 hard 필터(시군구 교집합) 통과한 같은 지역 이벤트들.
        // 코드 granularity 차이(군레벨 4886000000 vs 읍면동 4886036000)를 흡수하려 시군구(앞 5자) 교집합으로 매칭.
        // 같은 시군구·같은 사건이 읍면동 태깅 차이로 갈리던 과소병합(예: 산청 산불 시천면↔군레벨) 차단.
        List<Object[]> candidates = disasterEventRepository.findTopCandidates(
                embeddingText, sigunguPrefixes(regionCodes), since, regionalTypeNames());

        // 6-3) top-3 후보 로깅 (임계값 튜닝 / 디버깅용)
        logCandidates(alert.getId(), candidates);

        // 6-4) 임계값 판정 — 같은 지역 후보 중 코사인 거리 <= merge-max-distance 면 머지
        double mergeMaxDistance = configuredMergeMaxDistance;
        // 판정 기록: 조회 결과 그대로(0건이면 빈 목록)와 적용 기준을 남긴다.
        for (Object[] row : candidates) {
            Long eventId = ((Number) row[0]).longValue();
            double dist = ((Number) row[1]).doubleValue();
            if (dist <= mergeMaxDistance && !isOtherFireLocation(alert, eventId)) {
                mergeIntoExisting(eventId, alert, 1.0 - dist, MergeMethod.EMBEDDING);
                return;
            }
        }

        // 6-5) 인접 시군구 후보 — 사고성 유형만, 임계값 병합만(LLM 폴백 없음).
        if (tryMergeAdjacent(alert, embeddingText, regionCodes, mergeMaxDistance)) {
            return;
        }

        // 6-6) LLM 폴백 — 임베딩은 임계 미만이지만 같은 사건일 수 있는 사고성 알림을 LLM 으로 판정.
        //     "서소문 고가 붕괴"처럼 같은 사고를 여러 기관이 다른 측면(도로통제/열차중지)으로 보내
        //     본문 임베딩이 갈리는 케이스를 묶는다. 폭염 등 기상특보는 화이트리스트에서 제외(과병합 방지).
        if (tryLlmFallback(alert, candidates, mergeMaxDistance)) {
            return;
        }

        createNewEvent(alert, regionCodes[0], extractFirstRegionName(alert), false);
    }

    /**
     * 사고성 유형의 인접 시군구 후보 병합 — 같은 사고가 시군구 경계를 넘어 인접 시군구로 번지면 시군구가
     * 달라 같은 시군구 hard 필터에서 갈라지던 것을 잡는다.
     *
     * <p>임계값(mergeMaxDistance)만 쓰고 LLM 폴백은 태우지 않는다 — 지역 제약이 느슨해진 만큼 borderline 까지
     * 넓히면 별개 사고를 합칠 위험이 커서다. 윈도우도 같은 시군구보다 짧은 adjacent-window-hours 를 쓴다.
     * 비사고성(폭염·호우 등 템플릿형)은 시군구 간 다리(blob)가 생기므로 대상이 아니다.
     * 후보 이벤트에도 LLM 폴백과 같은 가드(후보도 사고성 유형)를 적용하고, 거기에 더해 이 경로 전용 이벤트 나이 상한
     * ({@link #withinAdjacentEventAge}, 후보 첫 알림 기준 adjacent-max-event-age-hours)을 건다.
     *
     * @return 인접 이벤트에 병합했으면 true
     */
    private boolean tryMergeAdjacent(DisasterAlert alert, String embeddingText, String[] regionCodes,
                                     double mergeMaxDistance) {
        if (!isAccidentType(alert.getDisasterType())) {
            return false;
        }
        LocalDateTime adjacentSince = alert.getCreatedAt().minusHours(adjacentWindowHours);
        List<Object[]> adjacent = disasterEventRepository.findTopAdjacentCandidates(
                embeddingText, sigunguPrefixes(regionCodes), adjacentSince, regionalTypeNames());
        // 실제로 조회한 경우만 기록한다(조기 return 한 비사고성은 null 유지) — 0건이면 빈 목록.
        log.info("clusterNewAlert: alertId={} 인접 시군구 후보 {}건 (윈도우 {}h)",
                alert.getId(), adjacent.size(), adjacentWindowHours);
        logCandidates(alert.getId(), adjacent);

        // 거리 오름차순이므로 임계 이내의 첫 후보가 가장 가까운 이벤트.
        for (Object[] row : adjacent) {
            Long eventId = ((Number) row[0]).longValue();
            double dist = ((Number) row[1]).doubleValue();
            if (dist > mergeMaxDistance) {
                continue;
            }
            // 가드 실패 후보는 건너뛰고 다음(더 먼) 후보를 본다.
            DisasterEvent ev = disasterEventRepository.findById(eventId).orElse(null);
            if (allowsAccidentMerge(ev) && withinAdjacentEventAge(alert, ev) && !isOtherFireLocation(alert, eventId)) {
                mergeIntoExisting(eventId, alert, 1.0 - dist, MergeMethod.EMBEDDING);
                return true;
            }
        }
        return false;
    }

    /**
     * 인접 병합 전용 이벤트 나이 상한 — 후보 이벤트 첫 알림부터 새 알림까지 adjacent-max-event-age-hours 이내(경계 포함).
     * 인접 병합이 last_alert_at 윈도우를 계속 밀어 안내문이 44일·7개 시군구로 연쇄 병합되던 문제(평가 DB 실측) 차단.
     * 첫 알림 시각을 모르면 나이를 증명할 수 없으므로 거부한다. 같은 시군구 경로(tryLlmFallback)에는 적용하지 않는다.
     */
    private boolean withinAdjacentEventAge(DisasterAlert alert, DisasterEvent ev) {
        if (ev == null || ev.getFirstAlertAt() == null) {
            return false;
        }
        return !alert.getCreatedAt().isAfter(ev.getFirstAlertAt().plusHours(adjacentMaxEventAgeHours));
    }

    /**
     * borderline 후보(임베딩 임계 미만, ceil 이내)를 LLM 으로 동일 사건 판정해 머지 시도.
     *
     * <p>게이트: 사고성 유형(화이트리스트) + 동물·비정형 아님
     * (동물은 cross-region 단계, 인물은 {@link #clusterPerson} 앞단에서 이미 분기). 후보가 없거나
     * LLM 이 NONE(보수적)이면 false → 신규 이벤트로 진행.
     *
     * @return LLM 이 같은 사건으로 판정해 머지하면 true
     */
    private boolean tryLlmFallback(DisasterAlert alert, List<Object[]> candidates, double mergeMaxDistance) {
        if (!isAccidentType(alert.getDisasterType()) || isAnimalCase(alert.getMessage())) {
            return false;
        }

        // borderline 후보: 임베딩 임계는 못 넘었지만(>mergeMaxDistance) ceil 이내인 같은 지역 후보.
        // candidates 는 거리 ASC 정렬이라 가까운 후보부터 담긴다.
        List<Long> borderlineIds = new ArrayList<>();
        for (Object[] row : candidates) {
            double dist = ((Number) row[1]).doubleValue();
            if (dist > mergeMaxDistance && dist <= llmFallbackDistanceCeil) {
                borderlineIds.add(((Number) row[0]).longValue());
            }
        }
        if (borderlineIds.isEmpty()) {
            return false;
        }

        // 후보 이벤트도 사고성 유형(seed 기준)이어야 머지 — 화이트리스트 알림이 기상특보(호우/한파/풍랑)
        // 이벤트에 빨려들어가는 과병합 차단. (예: '비 예보' 호우 이벤트에 '난방기 화재' 알림이 흡수되던 케이스)
        Map<Long, String> repMessages = representativeMessages(borderlineIds);
        List<EventLLMDecisionService.Candidate> cands = new ArrayList<>(borderlineIds.size());
        for (Long id : borderlineIds) {
            if (!allowsAccidentMerge(disasterEventRepository.findById(id).orElse(null)) || isOtherFireLocation(alert, id)) {
                continue;
            }
            cands.add(new EventLLMDecisionService.Candidate(id, repMessages.getOrDefault(id, "")));
        }
        if (cands.isEmpty()) {
            return false;
        }

        Integer pick = llmDecisionService.pickSameGeneralIncident(alert.getMessage(), cands);
        // LLM 을 실제로 부른 알림만 기록한다(가드에서 걸러져 부르지 않은 알림은 llm_called=false 유지).
        if (pick == null) {
            return false;
        }
        Long targetEventId = cands.get(pick).eventId();
        log.info("clusterNewAlert(LLM폴백): alertId={} → event={} 같은 사건 판정 머지 (type={}, 후보 {}건)",
                alert.getId(), targetEventId, alert.getDisasterType(), cands.size());
        mergeIntoExisting(targetEventId, alert, null, MergeMethod.LLM_FALLBACK);
        return true;
    }

    /**
     * 후보 이벤트가 사고성 유형 병합 대상인지 — LLM 폴백과 인접 병합이 공유하는 가드 하나.
     * 후보 이벤트도 사고성 유형이어야 한다(기상특보 이벤트에 화재 알림이 흡수되는 과병합 차단).
     *
     * <p>예전에는 화재에만 "후보 이벤트의 마지막 알림이 72h 초과로 오래되면 제외" 가드를 더 걸었으나 2026-11-07 제거했다.
     * <b>무동작이라서가 아니라 실제로 발동하던 가드를 뗀 것이다</b> — 화재의 폴백 후보 윈도우가 후보 검색 쿼리와 같은
     * 168h({@code clustering.candidate-time-window-hours})로 넓어지고, 나머지 13개 사고성 유형과 같아진다.
     * 근거는 평가 사본 실측이다: 이 가드가 화재 알림 78건을 폴백 대상에서 빼고 있었고, 그중에는 발생 알림과 3일 뒤
     * "완진·상황 종료" 공지가 서로 다른 단발 이벤트로 갈린 건이 있었다(거제 폐차장 화재, 간격 79.7h, text-embedding-3-small 거리 0.3796).
     * <b>측정된 대가(2026-11-08 통제 실험, 분류 완비 사본에서 가드 유무만 바꿔 2회 재클러스터링)</b>:
     * 평가 셋에서 과소병합 36.7% → 35.0%, 과병합 5.0% → 7.1%. 쌍 단위로는 고쳐짐 1(거제 폐차장 발생↔완진),
     * 새로 틀림 1(시흥 정왕동 ↔ 광석동, 156h 간격의 별개 화재). 전체 말뭉치에서 이 변경이 새로 연 병합은
     * <b>화재 72h 초과 35건</b>이고, 그중 12건을 원문으로 확인한 결과 같은 화재 1건(거제), 판정 애매 1건(흑석역),
     * 같은 시군구의 번지·동이 다른 <b>별개 화재 10건</b>이었다. <b>이 대가를 알고 유지하기로 했다</b>(사용자 결정).
     * 되살리거나 좁히려면(예: "완진·상황 종료" 문자에만 예외) 이 수치가 출발점이다. (인접 경로의 이벤트 나이 상한은 별개이며
     * {@link #withinAdjacentEventAge} 가 맡는다. 그 경로는 조회 윈도우가 48h 라 옛 72h 가드가 원래 무동작이었다.)
     */
    private boolean allowsAccidentMerge(DisasterEvent ev) {
        return ev != null && isAccidentType(ev.getPrimaryDisasterType());
    }

    /**
     * 새 화재 알림이 후보 이벤트와 다른 장소면 true. true 면 그 후보에는 붙이지 않는다.
     * <p>예: 새 문자 "상마리 169", 3시간 전 이벤트 "옹정리 325" → true
     */
    private boolean isOtherFireLocation(DisasterAlert alert, Long eventId) {
        DisasterEvent event = disasterEventRepository.findById(eventId).orElse(null);              // 후보 이벤트를 읽는다
        if (event == null) {
            return false;
        }
        Duration sinceLastAlert = Duration.between(event.getLastAlertAt(), alert.getCreatedAt());  // 마지막 문자에서 지난 시간
        return FireLocation.applies(alert.getDisasterType(), alert.getMessage(), sinceLastAlert)   // 장소를 따질 알림인지 먼저 본다
                && FireLocation.conflicts(alert.getDisasterType(), alert.getMessage(),             // 따질 때만 장소를 비교한다
                disasterEventRepository.findMessagesByEventId(eventId), sinceLastAlert);           // 이벤트에 든 문자 본문을 읽는다
    }

    /** 사고성 유형 화이트리스트 매칭 (LLM 폴백 적용 대상). */
    private boolean isAccidentType(String type) {
        if (type == null) {
            return false;
        }
        if (accidentTypes == null) {
            accidentTypes = Arrays.stream(accidentTypesCsv.split(","))
                    .map(String::trim).filter(s -> !s.isEmpty())
                    .collect(Collectors.toSet());
        }
        return accidentTypes.contains(type.trim());
    }

    /** 동물·비정형(탈출/출몰/멧돼지 등) 알림 여부 — LLM 폴백 제외(cross-region 담당). */
    private boolean isAnimalCase(String msg) {
        if (msg == null) {
            return false;
        }
        if (animalPattern == null) {
            animalPattern = Pattern.compile(animalKeywords);
        }
        return animalPattern.matcher(msg).find();
    }

    /** 후보 이벤트들의 대표(seed) 본문 조회 → {eventId: message}. LLM 프롬프트용. */
    private Map<Long, String> representativeMessages(List<Long> eventIds) {
        Map<Long, String> map = new HashMap<>();
        for (Object[] row : disasterEventRepository.findRepresentativeMessages(eventIds)) {
            map.put(((Number) row[0]).longValue(), (String) row[1]);
        }
        return map;
    }

    /**
     * 알림 임베딩을 pgvector 텍스트로 돌려준다 — 저장된 게 있으면 재사용하고, 없을 때만 생성·저장한다.
     * 재클러스터링(임계값 튜닝)에서 임베딩 호출을 알림당 1회로 묶으려는 것이다.
     * 임베딩 경로와 동물 경로가 같이 쓴다. 임베딩 서버가 실패하면 예외가 clusterNewAlert 의 try/catch 까지 올라가
     * 이 알림은 미배정·임베딩 없음으로 남는다(00:30 구조 검사가 센다).
     */
    private String ensureEmbedding(DisasterAlert alert) {
        String embeddingText = alertEmbeddingRepository.findEmbeddingText(alert.getId());
        if (embeddingText == null) {
            float[] embedding = embed(List.of(alert.getMessage())).get(0);
            embeddingText = toVectorText(embedding);
            alertEmbeddingRepository.updateEmbedding(alert.getId(), embeddingText);
        }
        return embeddingText;
    }

    /**
     * 임베딩을 "저장만" 해 두되 실패는 삼킨다 — 규칙으로 병합하는 경로가 부가 작업 때문에 막히면
     * 알림이 미배정으로 남기 때문이다. 실패한 알림은 임베딩이 비어 남아 00:30 구조 검사가 세어 주므로
     * 사람이 조치할 장애가 아니라 warn 으로 둔다(error 는 사람이 조치할 것만). 확인할 곳: 이 warn 로그의 alertId.
     */
    private void storeEmbeddingBestEffort(DisasterAlert alert) {
        if (alertEmbeddingRepository.findEmbeddingText(alert.getId()) != null) {
            return;
        }
        // 외부 임베딩 API 실패만 삼킨다. DB 오류까지 삼키면 PostgreSQL 이 그 트랜잭션을 중단시켜 이어지는 병합 저장도
        // 실패하고 원인이 가려진다 — DB 오류는 다른 경로처럼 그대로 올린다
        float[] embedding;
        try {
            embedding = embed(List.of(alert.getMessage())).get(0);
        } catch (RuntimeException e) {
            log.warn("규칙 병합 경로(지역 한정·전국 행사) 임베딩 생성 실패 — 병합은 계속한다: alertId={} reason={}",
                    alert.getId(), e.toString());
            return;
        }
        alertEmbeddingRepository.updateEmbedding(alert.getId(), toVectorText(embedding));
    }

    /**
     * 알림 본문마다 지시문을 앞에 붙여 임베딩 서버에 보낸다(임베딩 호출은 모두 이 메서드를 거친다).
     * <p>예: ["산불 발생", "도로 통제"] → 서버 입력 [지시문 + "산불 발생", 지시문 + "도로 통제"], 벡터 2개(1024차원)
     */
    private List<float[]> embed(List<String> messages) {
        return embeddingModel.embed(messages.stream().map(message -> EMBEDDING_INSTRUCTION + message).toList());
    }

    /**
     * 클래스패스의 embedding/instruction.txt 를 공백·줄바꿈을 다듬지 않고 UTF-8 로 읽는다.
     * <p>예: 103바이트 파일(끝이 "Query: ") → 같은 103자 문자열
     */
    private static String readEmbeddingInstruction() {
        try (InputStream in = EventClusteringService.class.getResourceAsStream("/embedding/instruction.txt")) {
            if (in == null) {
                throw new IllegalStateException("클래스패스에 embedding/instruction.txt 가 없다");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * 동물 탈출·출몰 클러스터링 — 종(늑대·멧돼지 등)을 하드게이트로 삼아 같은 종의 이벤트만 후보로 올리고,
     * 후보가 있으면 LLM 이 같은 사건인지 고른다. 기준: CLUSTERING_CRITERIA.md 3절 2번.
     *
     * <p>동물 문자는 "[지역] 인근 [동물] 출몰/탈출" 거의 같은 템플릿이라 임베딩만으로는 종을 못 가르고
     * (늑대 탈출 ≈ 멧돼지 출몰), 지역 hard 필터를 쓰면 이동하는 동물이 시군구마다 이벤트로 쪼개진다.
     * 그래서 종은 정규식으로 못 박고, 이동종은 시도·토착종은 시군구 단위로 후보를 넓힌다.
     *
     * @return 동물로 처리하면 true. 기타가 아니거나 종 미식별·지역 없음이면 false → 기존 경로(임베딩 등)로.
     */
    private boolean clusterAnimal(DisasterAlert alert) {
        // 1) 게이트 — 종이 식별돼야만 동물 경로. 미식별 "출몰" 문자는 기존 임베딩 경로(보수적)로 보낸다.
        String species = "기타".equals(alert.getDisasterType()) ? AnimalIdentity.species(alert.getMessage()) : null;
        if (species == null) {
            return false;
        }
        // 2) 지역이 없으면 후보 게이트(IN 목록)를 만들 수 없다 — 임베딩 경로의 NO_REGION 처리에 맡긴다.
        //    코드가 있어도 전부 짧아 종 단위(시군구 5자·시도 2자)로 못 자르면 빈 IN () 쿼리가 오류가 나므로 같이 넘긴다.
        String[] regionCodes = extractRegionCodes(alert);
        String[] unitCodes = codePrefixes(regionCodes, AnimalIdentity.isEndemic(species) ? 5 : 2);
        if (unitCodes.length == 0) {
            return false;
        }

        // 3) 같은 종 후보 조회(시간 상한은 알림 시각 — 백필에서 판정 순간에 없던 미래 이벤트 차단).
        String embeddingText = ensureEmbedding(alert);
        List<Object[]> rows = findAnimalCandidates(alert, species, embeddingText, unitCodes);

        // 4) 후보가 없으면 LLM 을 부르지 않는다(호출당 비용) — 곧바로 새 이벤트.
        if (rows.isEmpty()) {
            log.info("clusterNewAlert(동물): alertId={} 종={} → 후보 없음, 신규 이벤트", alert.getId(), species);
            createNewEvent(alert, regionCodes[0], extractFirstRegionName(alert), false);
            return true;
        }

        // 5) LLM 이 후보 중 같은 사건을 고른다. 템플릿이 같아 거리만으로는 못 가르므로 후보가 있으면 항상 부른다.
        List<EventLLMDecisionService.Candidate> cands = toAnimalCandidates(rows);
        Integer pick = llmDecisionService.pickSameIncident(alert.getMessage(), cands);

        // 6) 못 고르거나 병합하면 blob 이 되는 이벤트면 새 이벤트 — 지나치게 큰 이벤트로 번지는 걸 막는다.
        if (pick == null || exceedsAnimalSpanCap(cands.get(pick).eventId())) {
            log.info("clusterNewAlert(동물): alertId={} 종={} → 같은 사건 없음/상한 초과, 신규 이벤트 (후보 {}건)",
                    alert.getId(), species, cands.size());
            createNewEvent(alert, regionCodes[0], extractFirstRegionName(alert), false);
            return true;
        }
        Long targetEventId = cands.get(pick).eventId();
        log.info("clusterNewAlert(동물): alertId={} 종={} → event={} LLM 같은 사건 머지 (후보 {}건)",
                alert.getId(), species, targetEventId, cands.size());
        mergeIntoExisting(targetEventId, alert, null, MergeMethod.LLM);
        return true;
    }

    /**
     * 동물 후보 이벤트 조회 — 토착종(멧돼지·들개·뱀)은 시군구 인접, 이동종(늑대·사슴·곰·소)은 시도 인접.
     * 토착종을 시도로 넓히면 인접 시도를 타고 전국이 한 사건으로 묶이는 과병합이 나서 단위를 나눈다.
     * 거리 상한은 1 - similarity-floor, 자기 이벤트는 아직 없으므로 selfEventId=-1(제외 없음).
     */
    private List<Object[]> findAnimalCandidates(DisasterAlert alert, String species, String embeddingText,
                                                String[] unitCodes) {
        LocalDateTime until = alert.getCreatedAt();
        LocalDateTime since = until.minusHours(crossRegionWindowHours);
        String speciesRegex = AnimalIdentity.speciesRegex(species);
        double maxDistance = 1.0 - crossRegionSimilarityFloor;
        // unitCodes 는 호출 측이 종에 맞춰 자른 지역 코드(토착종 시군구 5자, 이동종 시도 2자)
        if (AnimalIdentity.isEndemic(species)) {
            return disasterEventRepository.findCrossRegionCandidatesSigungu(embeddingText, since, until, -1L,
                    speciesRegex, List.of(unitCodes), maxDistance, crossRegionTopK);
        }
        return disasterEventRepository.findCrossRegionCandidatesSido(embeddingText, since, until, -1L,
                speciesRegex, List.of(unitCodes), maxDistance, crossRegionTopK);
    }

    /** 후보 행(거리순)을 대표 본문과 묶어 LLM 입력으로 — 순서를 유지해야 LLM 이 돌려준 index 가 맞는다. */
    private List<EventLLMDecisionService.Candidate> toAnimalCandidates(List<Object[]> rows) {
        List<Long> ids = new ArrayList<>(rows.size());
        for (Object[] row : rows) {
            ids.add(((Number) row[0]).longValue());
        }
        Map<Long, String> repMessages = representativeMessages(ids);
        List<EventLLMDecisionService.Candidate> cands = new ArrayList<>(ids.size());
        for (Long id : ids) {
            cands.add(new EventLLMDecisionService.Candidate(id, repMessages.getOrDefault(id, "")));
        }
        return cands;
    }

    /**
     * 대상 이벤트가 알림 1건을 더 흡수하면 너무 커지는지 — 알림 수(span-cap-alerts) 또는 걸친 시도 수
     * (span-cap-sido) 상한. 이벤트를 못 찾으면 안전하게 상한 초과로 본다(새 이벤트가 오병합보다 낫다).
     */
    private boolean exceedsAnimalSpanCap(Long targetEventId) {
        DisasterEvent target = disasterEventRepository.findById(targetEventId).orElse(null);
        if (target == null || target.getAlertCount() + 1 > crossRegionSpanCapAlerts) {
            return true;
        }
        return disasterEventRepository.countDistinctSidoByEventId(targetEventId) >= crossRegionSpanCapSido;
    }

    /**
     * 실종 인물 신원 클러스터링 — 같은 이름+나이+키 이벤트에 머지(시군구·임베딩 무관), 없으면 신규.
     *
     * <p>실종 경찰문자는 "OOO씨(성별,N세) …cm" 정형이라 동일인을 결정적으로 식별할 수 있다.
     * 임베딩+지역으로 묶으면 (a) 지역 옮긴 같은 사람을 못 묶고 (b) 같은 시군구의 다른 실종자를
     * 템플릿 유사도로 잘못 묶는다. 그래서 인물은 이 경로로만 처리(LLM·임베딩 미사용, recluster 공짜).
     *
     * @return 인물로 처리하면 true, 아니면(일반 재난·동물·비정형) false → 임베딩 경로로.
     */
    private boolean clusterPerson(DisasterAlert alert) {
        if (!"기타".equals(alert.getDisasterType()) || !MissingPersonIdentity.isPerson(alert.getMessage())) {
            return false;
        }
        String name = MissingPersonIdentity.name(alert.getMessage());
        String age = MissingPersonIdentity.age(alert.getMessage());
        String height = MissingPersonIdentity.height(alert.getMessage());
        String key = name + " " + age + "세" + (height == null ? "" : " " + height + "cm");

        LocalDateTime since = alert.getCreatedAt().minusHours(personWindowHours);
        // 같은 이름+나이+키 이벤트 (시군구 무관). selfEventId=-1 → 제외 없음(신규 알림), top-1.
        List<Object[]> rows = disasterEventRepository.findCrossRegionCandidatesByPerson(
                name, age, height, since, -1L, 1);
        if (!rows.isEmpty()) {
            Long targetEventId = ((Number) rows.get(0)[0]).longValue();
            mergeIntoExisting(targetEventId, alert, null, MergeMethod.IDENTITY);
            log.info("clusterNewAlert(인물): alertId={} → event={} 동일인 머지({})", alert.getId(), targetEventId, key);
        } else {
            String[] codes = extractRegionCodes(alert);
            createNewEvent(alert, codes.length > 0 ? codes[0] : null, extractFirstRegionName(alert), false);
            log.info("clusterNewAlert(인물): alertId={} → 신규 이벤트({})", alert.getId(), key);
        }
        return true;
    }

    /**
     * 전국 통합 유형 클러스터링 — 태풍처럼 본질적으로 지역 무관한 단일 사건 유형을, 윈도우 안의
     * 같은 유형 전국 broadcast 이벤트 하나에 머지(없으면 신규). 지역·임베딩을 보지 않는다.
     *
     * <p>태풍 알림은 대부분 시군구 단위로 따로 발송돼({@code sigungu_span=1}) {@link #clusterBroadcast}
     * 의 span 게이트({@code maxRegionSpan})를 못 넘고, local 임베딩 경로의 지역 hard 필터에 막혀
     * 시군구마다 별도 이벤트가 됐다. 유형 자체를 키로 삼아 이 파편화를 막는다. 인물 IDENTITY 와 같은
     * 철학(유형이 신원). 같은 윈도우(기본 7일) 안의 연속 발송은 같은 태풍으로 간주.
     *
     * @return 전국 통합 유형으로 처리하면 true, 아니면(일반 유형) false → 임베딩 경로로.
     */
    private boolean clusterGlobalType(DisasterAlert alert) {
        if (!isGlobalType(alert.getDisasterType())) {
            return false;
        }
        String type = alert.getDisasterType();
        LocalDateTime since = alert.getCreatedAt().minusHours(globalWindowHours);
        // 전국 broadcast(region_code=null) 이벤트만 키로 — broadcast 격리 규칙과 일관(local 과 안 섞임).
        Optional<DisasterEvent> target = disasterEventRepository
                .findLatestBroadcastNationwide(type, since);
        if (target.isPresent()) {
            mergeIntoExisting(target.get().getId(), alert, null, MergeMethod.GLOBAL_TYPE);
            upgradeGlobalTitleIfNamed(target.get().getId(), type, alert.getMessage());
            log.info("clusterNewAlert(전국통합): alertId={} → event={} 유형 머지({})",
                    alert.getId(), target.get().getId(), type);
        } else {
            createNewEvent(alert, null, "전국", true);
            log.info("clusterNewAlert(전국통합): alertId={} → 신규 전국 이벤트({})", alert.getId(), type);
        }
        return true;
    }

    /** 전국 통합 유형(태풍 등) 화이트리스트 매칭 — 지역·임베딩 무관 단일 이벤트 대상. */
    private boolean isGlobalType(String type) {
        if (type == null) {
            return false;
        }
        if (globalTypes == null) {
            globalTypes = Arrays.stream(globalTypesCsv.split(","))
                    .map(String::trim).filter(s -> !s.isEmpty())
                    .collect(Collectors.toSet());
        }
        return globalTypes.contains(type.trim());
    }

    /**
     * 전국 통합 태풍 이벤트 제목 승급 — 머지된 알림에 태풍명이 있고 이벤트 제목이 아직 기본("전국 태풍")
     * 이면 "태풍 {이름}"으로 올린다. 큰 태풍 이벤트의 첫 알림이 "태풍 북상 예상"처럼 이름 없이 시작해도
     * (예: 종다리) 이름을 가진 후속 알림에서 제목이 채워진다. 이미 이름이 붙었으면 갱신 쿼리가 no-op.
     */
    private void upgradeGlobalTitleIfNamed(Long eventId, String type, String message) {
        String name = DisasterEvent.extractTyphoonName(type, message);
        if (name != null) {
            disasterEventRepository.updateTitleIfEquals(
                    eventId, "태풍 " + name, DisasterEvent.genericGlobalTitle(type));
        }
    }

    /**
     * 지역 한정 유형 클러스터링 — 산불·산사태·홍수처럼 "유형+지역이 곧 사건"인 이산 재난을, 같은 시군구·
     * 같은 유형·유형별 윈도우 안의 기존 이벤트에 머지(없으면 신규). 지역·유형은 보되 임베딩·LLM 은 안 본다.
     *
     * <p>이 유형들은 한 사건(산불/호우 episode)이 같은 시군구에서 며칠 burst 로 쏟아지며 본문 텍스트가
     * 갈려(바로 병합 거리 초과) local 임베딩 경로가 한 사건을 수십 개로 파편화했다(예: 산청 산불 16조각). 유형
     * 자체를 키로 삼아 막는다 — 인물 IDENTITY·태풍 GLOBAL_TYPE 과 같은 철학이되, 태풍이 지역을 버리는
     * 것과 달리 <b>시군구 스코프</b>라 전국 blob 이 안 생긴다. episode 간 갭이 윈도우보다 커서(실측: 산불
     * 재발화 7~30일, 호우성 같은 날 burst 후 9~25일) 서로 다른 episode 는 자연 분리된다.
     *
     * <p>윈도우는 유형별 — 현재 산불·산사태·홍수 모두 7일. 광역 broadcast
     * (span&gt;{@code maxRegionSpan})·지역 없음은 여기서 처리하지 않고 false → 기존 broadcast/임베딩
     * 경로로 넘긴다(전국 산불이 시군구로 안 쪼개지게 격리 유지).
     *
     * @return 지역 한정 유형으로 처리하면 true, 아니면(일반 유형·광역·지역없음) false → 임베딩 경로로.
     */
    private boolean clusterRegionalType(DisasterAlert alert) {
        Integer windowHours = regionalTypeWindowHours(alert.getDisasterType());
        if (windowHours == null) {
            return false;
        }
        String[] regionCodes = extractRegionCodes(alert);
        if (regionCodes.length == 0) {
            return false;  // 지역 없으면 시군구 키 못 만듦 → 임베딩 경로(신규 생성)로
        }
        // 광역 broadcast(다수 시군구)는 여기서 안 잡고 기존 broadcast 경로가 (시도+유형/전국) 키로 격리.
        // 전국 산불이 시군구마다 쪼개지지 않게 — span 게이트는 local 경로와 동일 기준.
        if (distinctSigunguCount(regionCodes) > maxRegionSpan) {
            return false;
        }

        // 위 false 분기를 모두 통과해야 이 경로가 확정이다 — 인접 산불 병합(mergeIntoAdjacentRegionalEvent)도 REGIONAL.
        // 1) 병합 판단은 규칙(유형+시군구)만으로 한다 — 임베딩은 판단에 쓰지 않는다
        String[] sigungu = sigunguPrefixes(regionCodes);
        LocalDateTime since = alert.getCreatedAt().minusHours(windowHours);
        Optional<Long> target = disasterEventRepository.findRegionalTypeMergeTarget(
                alert.getDisasterType(), sigungu, since);
        if (target.isPresent()) {
            mergeIntoExisting(target.get(), alert, null, MergeMethod.REGIONAL_TYPE);
            log.info("clusterNewAlert(지역 한정): alertId={} → event={} 유형+시군구 머지({}, window={}h)",
                    alert.getId(), target.get(), alert.getDisasterType(), windowHours);
        } else if (!mergeIntoAdjacentRegionalEvent(alert, sigungu)) {
            createNewEvent(alert, regionCodes[0], extractFirstRegionName(alert), false);
            log.info("clusterNewAlert(지역 한정): alertId={} → 신규 이벤트({}, window={}h)",
                    alert.getId(), alert.getDisasterType(), windowHours);
        }
        // 2) 판단이 끝난 뒤 임베딩만 저장한다 — 안 남기면 00:30 구조 검사가 "임베딩 없음"을 장애로 센다.
        //    다른 유형 문자의 후보 검색에서는 쿼리가 지역 한정 유형 알림 임베딩을 빼 주므로 묶음 결과는 바뀌지 않는다
        storeEmbeddingBestEffort(alert);
        return true;
    }

    /**
     * 같은 시군구에 이벤트가 없을 때, 인접 시군구의 진행 중인 사건 이벤트(마지막 알림 24h 이내)에 병합한다.
     * 2025-03 경북 대형 산불이 의성→안동→청송→영양→영덕 시군구별 5개 이벤트로 쪼개진 사례 때문이며,
     * 대상 유형은 {@code regional-adjacent-types}(현재 산불)뿐이다. span 초과는 이 메서드에
     * 오기 전에 이미 분기되어 인접 조회를 하지 않는다. 병합 방식은 새 enum 값 없이 REGIONAL_TYPE 을 재사용.
     *
     * @return 병합했으면 true, 대상 유형이 아니거나 인접 이벤트가 없으면 false(호출 측이 신규 생성)
     */
    private boolean mergeIntoAdjacentRegionalEvent(DisasterAlert alert, String[] sigungu) {
        String type = alert.getDisasterType();
        if (type == null || !parseCsvSet(regionalAdjacentTypesCsv).contains(type.trim())) {
            return false;
        }
        LocalDateTime since = alert.getCreatedAt().minusHours(regionalAdjacentWindowHours);
        Optional<Long> target = disasterEventRepository.findRegionalTypeAdjacentMergeTarget(type, sigungu, since);
        if (target.isEmpty()) {
            return false;
        }
        mergeIntoExisting(target.get(), alert, null, MergeMethod.REGIONAL_TYPE);
        log.info("clusterNewAlert(지역 한정·인접): alertId={} → event={} 인접 시군구 병합({}, window={}h)",
                alert.getId(), target.get(), type, regionalAdjacentWindowHours);
        return true;
    }

    /**
     * 지속형 유형(폭염·한파·대설·강풍·가축질병) 클러스터링 — "유형 + 시군구"가 곧 하나의 이벤트.
     * 같은 시군구에서 같은 유형의 발령이 끊김 없이 이어지는 동안은 문장 유사도와 무관하게 합친다
     * (연쇄 병합은 의도). 끊김 기준은 마지막 알림 이후 {@code sustained-window-hours}. 본문은 보지 않는다.
     *
     * <p>시군구가 정확히 1개면 위 키 병합, 2개 이상(다지역)이면 지역 이벤트 후보에서 빼고 곧바로 광역
     * (broadcast) 경로로 보낸다(span 이 maxRegionSpan 이하든 초과든 동일). 다지역 알림을 임베딩 경로에 두면
     * footprint 교집합 머지가 서로 다른 시군구의 지역 이벤트를 이어 붙여(시군구 간 다리) 폭염 이벤트 하나가
     * 43개 시군구·7개 시도·612건까지 커졌기 때문이다. 사고성·비대상 유형은 사고 전파를 허용해야 하므로
     * 이 분기를 타지 않는다.
     *
     * @return 지속형으로 처리하면 true (지역코드가 없으면 false)
     */
    private boolean clusterSustainedType(DisasterAlert alert) {
        String type = alert.getDisasterType();
        if (!isSustainedType(type)) {
            return false;
        }
        String[] regionCodes = extractRegionCodes(alert);
        if (regionCodes.length == 0) {
            return false;
        }
        int sigunguSpan = distinctSigunguCount(regionCodes);
        if (sigunguSpan > 1) {
            clusterBroadcast(alert, regionCodes, sigunguSpan);   // 경로는 BROADCAST 로 기록된다
            return true;
        }
        LocalDateTime since = alert.getCreatedAt().minusHours(sustainedWindowHours);
        Optional<Long> target = disasterEventRepository.findRegionalTypeMergeTarget(
                type, sigunguPrefixes(regionCodes), since);
        if (target.isPresent()) {
            mergeIntoExisting(target.get(), alert, null, MergeMethod.REGIONAL_TYPE);
            log.info("clusterNewAlert(지속형): alertId={} → event={} 유형+시군구 머지({}, window={}h)",
                    alert.getId(), target.get(), type, sustainedWindowHours);
        } else {
            createNewEvent(alert, regionCodes[0], extractFirstRegionName(alert), false);
            log.info("clusterNewAlert(지속형): alertId={} → 신규 이벤트({}, window={}h)",
                    alert.getId(), type, sustainedWindowHours);
        }
        return true;
    }

    /** 지속형 유형 매칭. 유형 null 이거나 목록이 비어 있으면 적용하지 않는다. */
    private boolean isSustainedType(String type) {
        if (type == null) {
            return false;
        }
        if (sustainedTypes == null) {
            sustainedTypes = parseCsvSet(sustainedTypesCsv);
        }
        return sustainedTypes.contains(type.trim());
    }

    /** 쉼표 구분 목록 → 집합. null/빈 값은 빈 집합(설정이 없으면 해당 기능을 적용하지 않는다). */
    private static Set<String> parseCsvSet(String csv) {
        if (csv == null) {
            return Set.of();
        }
        return Arrays.stream(csv.split(","))
                .map(String::trim).filter(s -> !s.isEmpty())
                .collect(Collectors.toSet());
    }

    /**
     * 지역 한정 유형이면 유형별 머지 윈도우(시간), 아니면 null. CSV {@code "유형:시간,유형:시간"} 1회 파싱.
     * 잘못된 토큰은 건너뛴다(부분 실패가 전체를 막지 않게).
     */
    private Integer regionalTypeWindowHours(String type) {
        if (type == null) {
            return null;
        }
        return regionalTypeWindowMap().get(type.trim());
    }

    /** 지역 한정 유형 이름들 — 임베딩 후보 검색이 이 유형 알림의 임베딩을 거리 계산에서 빼도록 넘긴다. */
    private String[] regionalTypeNames() {
        return regionalTypeWindowMap().keySet().toArray(new String[0]);
    }

    /** regionalTypesCsv 를 1회 파싱해 캐시한다. */
    private Map<String, Integer> regionalTypeWindowMap() {
        if (regionalTypeWindows == null) {
            Map<String, Integer> m = new HashMap<>();
            for (String pair : regionalTypesCsv.split(",")) {
                String[] kv = pair.split(":");
                if (kv.length == 2) {
                    try {
                        m.put(kv[0].trim(), Integer.parseInt(kv[1].trim()));
                    } catch (NumberFormatException e) {
                        log.warn("regional-types 파싱 실패: '{}' — 건너뜀", pair);
                    }
                }
            }
            regionalTypeWindows = m;
        }
        return regionalTypeWindows;
    }

    /**
     * top-3 후보 정보 로깅. 어떤 후보가 임계값을 못 넘었는지 알아야 임계값 튜닝 가능.
     */
    private void logCandidates(Long alertId, List<Object[]> candidates) {
        if (candidates.isEmpty()) {
            log.info("clusterNewAlert: alertId={} 후보 0건 (윈도우 안에 이벤트 없음)", alertId);
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < candidates.size(); i++) {
            Object[] c = candidates.get(i);
            sb.append(String.format(Locale.ROOT, "[#%d event=%d dist=%.4f] ",
                    i + 1,
                    ((Number) c[0]).longValue(),
                    ((Number) c[1]).doubleValue()));
        }
        log.info("clusterNewAlert: alertId={} top-{} 후보: {}", alertId, candidates.size(), sb.toString().trim());
    }


    /**
     * 기존 이벤트에 알림 머지. {@code similarity} 는 합류 시점 코사인 유사도(1 - dist)로,
     * 알림의 event_similarity_score 에 저장한다. broadcast 머지(임베딩 미사용)는 null 을 넘긴다.
     * {@code method} 는 합류 방식 표식(EMBEDDING/BROADCAST).
     */
    private void mergeIntoExisting(Long eventId, DisasterAlert alert, Double similarity, MergeMethod method) {
        // 1) 이벤트를 실제로 읽는다 — 건수·마지막 시각을 엔티티가 스스로 올려야 하므로 프록시 참조로는 안 된다.
        //    후보 검색 직후라 없을 수 없지만, 없으면 예외로 실패시킨다(clusterNewAlert 의 try/catch 가 잡아 로그).
        DisasterEvent event = disasterEventRepository.findById(eventId)
                .orElseThrow(() -> new IllegalStateException("머지 대상 이벤트가 없음: eventId=" + eventId));
        // 2) 이벤트 집계를 올리고 그 순번을 알림에 매긴다 — 이벤트는 dirty checking 대상이다.
        int seq = event.addAlert(alert.getCreatedAt());
        alert.assignToEvent(event, seq, similarity, method);
        // 3) 알림 쪽 변경을 저장하면서 즉시 flush 한다 — 알림 UPDATE 와 위 이벤트 UPDATE 가 함께 이 자리에서 나간다.
        //    save 만 쓰면 둘 다 트랜잭션 커밋 때 나가, DB 오류가 어느 알림 것인지 모르는 채 clusterNewAlert 밖에서 터진다.
        //    flush 하면 오류가 clusterNewAlert 의 try/catch 안에서 alertId 와 함께 로그로 남는다. 다만 트랜잭션은
        //    롤백 전용으로 표시돼 커밋 때 UnexpectedRollbackException 이 나므로, 다음 알림을 계속 처리하는 것은
        //    DisasterFetchScheduler 의 try/catch 가 맡는다.
        disasterAlertRepository.saveAndFlush(alert);
        log.info("clusterNewAlert: alertId={} → event={} 머지 (method={}, similarity={}, seq={})",
                alert.getId(), eventId, method, similarity, seq);
    }

    private void createNewEvent(DisasterAlert alert, String regionCode, String regionName, boolean broadcast) {
        createNewEvent(alert, regionCode, regionName, broadcast, null, null);
    }

    /**
     * {@code title} 이 null 이 아니면 자동 생성 제목 대신 그 제목으로 정하고, {@code scheduledEvent} 가 null 이 아니면
     * 행사 종류 키를 단다(둘 다 전국 예정 행사용 — 제목은 화면용, 종류는 같은 행사를 찾는 키).
     */
    private void createNewEvent(DisasterAlert alert, String regionCode, String regionName, boolean broadcast,
                                String title, NationalScheduledEvent scheduledEvent) {
        DisasterEvent event = DisasterEvent.createFromFirstAlert(
                alert.getDisasterType(),
                regionCode,
                regionName,
                alert.getMessage(),
                alert.getCreatedAt(),
                broadcast
        );
        if (title != null) {
            event.retitle(title);
        }
        if (scheduledEvent != null) {
            event.markScheduledEvent(scheduledEvent);
        }
        DisasterEvent saved = disasterEventRepository.save(event);
        alert.assignToEvent(saved, 1, null, MergeMethod.SEED);
        // 알림 배정을 즉시 flush 한다 — 머지 경로와 같은 이유(DB 오류를 커밋 시점이 아니라 이 자리에서 alertId 와 함께 남기기 위해).
        disasterAlertRepository.saveAndFlush(alert);
        log.info("clusterNewAlert: alertId={} → 신규 event={} (broadcast={}, title='{}')",
                alert.getId(), saved.getId(), broadcast, saved.getEventTitle());
    }

    /**
     * 광역 broadcast 알림 처리. local 이벤트와는 절대 안 섞고(규칙 1·2), 같은 broadcast 끼리만 묶는다.
     * 묶음 키는 시도 범위에 따라 두 갈래:
     * <ul>
     *   <li><b>전국</b> (시도 span &ge; {@code nationwide-sido-span}): 유형만 키, 라벨 "전국 {유형}",
     *       {@code primary_region_code=null}. 행안부 전국 호우/대설 안내가 시도별로 흩어지지 않게 통합.</li>
     *   <li><b>시도 광역</b> (그 미만): (최다 시군구 시도 + 유형) 키. 첫 지역이 아니라 <b>최다 시군구
     *       시도</b>를 써서 지역 목록 순서에 흔들리지 않게 함.</li>
     * </ul>
     *
     * <p>임베딩(본문)은 보지 않는다 — "발효/해제/격상" 처럼 본문이 달라도 같은 사건으로 묶기 위함.
     * 유형이 '기타'/null 이면 본문이 제각각(물놀이 안전수칙·댐방류 등)이라 머지하지 않고 신규로 둔다.
     */
    private void clusterBroadcast(DisasterAlert alert, String[] regionCodes, int sigunguSpan) {
        String type = alert.getDisasterType();
        boolean informative = DisasterEvent.isInformativeType(type);
        LocalDateTime since = alert.getCreatedAt().minusHours(candidateWindowHours);
        int sidoSpan = distinctSidoCount(regionCodes);

        // 전국 — 유형만 키
        if (sidoSpan >= nationwideSidoSpan) {
            if (informative) {
                // 전국 예정 행사 이벤트(예: "2026 민방위훈련", 유형 민방공)는 일반 광역 병합 대상에서 뺀다 — 행사 키워드가 없는
                // 실제 전국 민방공 경보가 훈련 이벤트에 묻히면 안 된다(CodeRabbit PR #347 지적). 행사 후속 알림은 키워드로
                // 행사 경로가 먼저 가져가므로 여기 오지 않는다. 제외는 쿼리 안(1건 고르기 전, scheduled_event IS NULL)에서 한다.
                Optional<DisasterEvent> target = disasterEventRepository
                        .findLatestBroadcastNationwide(type, since);
                if (target.isPresent()) {
                    log.info("clusterNewAlert: alertId={} 전국({}시도) → broadcast event={} 유형 머지({})",
                            alert.getId(), sidoSpan, target.get().getId(), type);
                    mergeIntoExisting(target.get().getId(), alert, null, MergeMethod.BROADCAST);
                    return;
                }
            }
            log.info("clusterNewAlert: alertId={} 전국({}시도) — 신규 broadcast 이벤트", alert.getId(), sidoSpan);
            createNewEvent(alert, null, "전국", true);
            return;
        }

        // 시도 광역 — (최다 시군구 시도 + 유형) 키
        String sido = dominantSidoPrefix(regionCodes);
        if (informative) {
            Optional<DisasterEvent> target = disasterEventRepository
                    .findLatestBroadcastBySido(
                            type, sido, since);
            if (target.isPresent()) {
                log.info("clusterNewAlert: alertId={} 광역({}시군구) → broadcast event={} 시도+유형 머지({} {})",
                        alert.getId(), sigunguSpan, target.get().getId(), sido, type);
                mergeIntoExisting(target.get().getId(), alert, null, MergeMethod.BROADCAST);
                return;
            }
        }
        log.info("clusterNewAlert: alertId={} 광역({}시군구>{}, {}시도) — 신규 broadcast 이벤트",
                alert.getId(), sigunguSpan, maxRegionSpan, sidoSpan);
        createNewEvent(alert, firstCodeOfSido(regionCodes, sido), sidoNameForPrefix(alert, sido), true);
    }

    /** 시도 코드(법정동 코드 앞 2자) — broadcast 시도 키. */
    private String sidoPrefix(String code) {
        return code != null && code.length() >= 2 ? code.substring(0, 2) : code;
    }

    /** 알림이 걸친 distinct 시도 수 — 전국/시도광역 분류용. */
    private int distinctSidoCount(String[] regionCodes) {
        java.util.Set<String> sido = new java.util.HashSet<>();
        for (String code : regionCodes) sido.add(sidoPrefix(code));
        return sido.size();
    }

    /** 가장 많은 시군구를 차지한 시도 prefix — 지역 목록 순서에 무관한 안정적 키. */
    private String dominantSidoPrefix(String[] regionCodes) {
        Map<String, Integer> count = new HashMap<>();
        for (String code : regionCodes) count.merge(sidoPrefix(code), 1, Integer::sum);
        return count.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .orElse(sidoPrefix(regionCodes[0]));
    }

    /** 지정 시도에 속한 첫 지역 코드 — primary_region_code 로 저장(StartingWith 매칭용). */
    private String firstCodeOfSido(String[] regionCodes, String sido) {
        for (String code : regionCodes) {
            if (sido.equals(sidoPrefix(code))) return code;
        }
        return regionCodes[0];
    }

    /** 지정 시도에 속한 지역명의 시도 토큰. 예: prefix "48" → "경상남도". */
    private String sidoNameForPrefix(DisasterAlert alert, String sido) {
        List<DisasterAlertRegion> regions = alert.getDisasterAlertRegions();
        if (regions == null) return null;
        for (DisasterAlertRegion r : regions) {
            String code = r.getId().getDistrictCode();
            if (code != null && sido.equals(sidoPrefix(code)) && r.getLegalDistrict() != null) {
                String name = r.getLegalDistrict().getName();
                if (name == null) return null;
                int sp = name.indexOf(' ');
                return sp < 0 ? name : name.substring(0, sp);
            }
        }
        return null;
    }

    /**
     * 지역 코드들의 distinct 시군구 prefix(앞 5자) — local 후보 지역 hard 필터를 읍면동이 아닌 시군구 단위로 맞춤.
     * 같은 사건이라도 한 알림은 군레벨(4886000000), 다른 알림은 읍면동(4886036000)으로 태깅돼 full code 정확
     * 일치로는 교집합이 0이 되던 과소병합(산청 산불 등)을 차단. 임베딩 거리 기준 + 시간 윈도우는 그대로라 같은
     * 시군구·유사본문·근접시각만 묶인다.
     */
    private String[] sigunguPrefixes(String[] regionCodes) {
        return codePrefixes(regionCodes, 5);
    }

    /** 지역 코드를 앞 {@code len}자로 잘라 distinct(순서 보존). 시군구=5, 시도=2. 짧은 코드는 건너뛴다. */
    private String[] codePrefixes(String[] regionCodes, int len) {
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
        for (String code : regionCodes) {
            if (code != null && code.length() >= len) set.add(code.substring(0, len));
        }
        return set.toArray(new String[0]);
    }

    /** 시군구(코드 앞 5자) 기준 distinct 개수 — 광역 알림 판정용. */
    private int distinctSigunguCount(String[] regionCodes) {
        java.util.Set<String> sigungu = new java.util.HashSet<>();
        for (String code : regionCodes) {
            sigungu.add(code.length() >= 5 ? code.substring(0, 5) : code);
        }
        return sigungu.size();
    }

    private String[] extractRegionCodes(DisasterAlert alert) {
        List<DisasterAlertRegion> regions = alert.getDisasterAlertRegions();
        if (regions == null || regions.isEmpty()) return new String[0];
        List<String> codes = new ArrayList<>();
        for (DisasterAlertRegion r : regions) {
            String code = r.getId().getDistrictCode();
            if (code != null && !code.isBlank()) codes.add(code);
        }
        return codes.toArray(new String[0]);
    }

    private String extractFirstRegionName(DisasterAlert alert) {
        List<DisasterAlertRegion> regions = alert.getDisasterAlertRegions();
        if (regions == null || regions.isEmpty()) return null;
        DisasterAlertRegion first = regions.get(0);
        LegalDistrict ld = first.getLegalDistrict();
        return ld == null ? null : ld.getName();
    }

    /**
     * float[] → pgvector text 표현. 예: "[0.013,-0.421,0.187]".
     * 공백/줄바꿈 없이 콤마로만 구분 — INSERT/UPDATE 양쪽에서 동일 형식 사용.
     */
    private static String toVectorText(float[] embedding) {
        StringBuilder sb = new StringBuilder(embedding.length * 12);
        sb.append('[');
        for (int i = 0; i < embedding.length; i++) {
            if (i > 0) sb.append(',');
            // Locale.ROOT 로 소수점 . 보장 (한국 로케일 ',' 회피)
            sb.append(String.format(Locale.ROOT, "%.6f", embedding[i]));
        }
        sb.append(']');
        return sb.toString();
    }
}
