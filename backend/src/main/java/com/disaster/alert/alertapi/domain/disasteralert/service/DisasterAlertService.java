package com.disaster.alert.alertapi.domain.disasteralert.service;

import com.disaster.alert.alertapi.api.DisasterOpenApiClient;
import com.disaster.alert.alertapi.domain.common.exception.CustomException;
import com.disaster.alert.alertapi.domain.common.exception.ErrorCode;
import com.disaster.alert.alertapi.domain.disasteralert.constant.StatsCacheNames;
import com.disaster.alert.alertapi.domain.disasteralert.dto.*;
import com.disaster.alert.alertapi.domain.disasteralert.model.Agency;
import com.disaster.alert.alertapi.domain.disasteralert.model.DashboardWindow;
import com.disaster.alert.alertapi.domain.disasteralert.model.DisasterAlert;
import com.disaster.alert.alertapi.domain.disasteralert.model.DisasterLevel;
import com.disaster.alert.alertapi.domain.disasteralert.model.RegionCodeUnit;
import com.disaster.alert.alertapi.domain.disasteralert.model.SenderLabel;
import com.disaster.alert.alertapi.domain.disasteralert.repository.DisasterAlertRepository;
import com.disaster.alert.alertapi.domain.disasteralert.repository.DisasterAlertTranslationRepository;
import com.disaster.alert.alertapi.domain.legaldistrict.model.LegalDistrict;
import com.disaster.alert.alertapi.domain.legaldistrict.service.LegalDistrictTranslationService;
import com.disaster.alert.alertapi.domain.weather.repository.WeatherHourlyCorrelationRollupRepository;
import com.disaster.alert.alertapi.global.service.LegalDistrictCache;
import com.disaster.alert.alertapi.global.translation.SupportedLanguage;
import com.disaster.alert.alertapi.global.translation.TranslationService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import com.disaster.alert.alertapi.domain.disasteralert.constant.EvictAllStatsCaches;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class DisasterAlertService {
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final DisasterAlertRepository disasterAlertRepository;
    private final DisasterAlertTranslationRepository translationRepository;
    private final AgencyService agencyService;
    private final PlatformTransactionManager transactionManager;

    private final DisasterOpenApiClient disasterOpenApiClient;
    private final ObjectMapper objectMapper;

    private final LegalDistrictCache legalDistrictCache;

    private final WeatherHourlyCorrelationRollupRepository weatherHourlyCorrelationRollupRepository;

    // ─── 다국어 응답용 의존성 ──────────────────────────────
    private final TranslationService translationService;                          // lazy 번역 (message/disasterType)
    private final LegalDistrictTranslationService legalDistrictTranslationService; // 법정동 번역 조회

    @PersistenceContext
    private EntityManager entityManager;

    // 입력: 공공 API 응답 JSON 문자열 ({"header":{"resultCode":"00"},"body":[{"SN":101,"MSG_CN":"[경주시] 호우주의보 발효","RCPTN_RGN_NM":"경상북도 경주시"}]})
    // 출력: 성공 여부와 새로 저장된 재난문자 id 목록 (예: (true, [501]), 새 문자가 없으면 (true, []), API 오류·파싱 전부 실패·저장 실패면 (false, []))
    // 새로 저장된 재난문자가 있을 때만(#result.savedIds()가 비어있지 않을 때만) /stats 캐시 전체 무효화.
    // 1분 스케줄러가 매번 돌아도 신규 alert가 없으면(대부분의 사이클) 캐시를 건드리지 않는다.
    @Transactional
    @EvictAllStatsCaches(condition = "!#result.savedIds().isEmpty()")  // 캐시를 전부 비우는 설정.
    public SaveResult saveData(String raw) {
        if (raw == null || raw.isBlank()) {
            log.warn("saveData: 원시 응답이 null/blank 입니다. 저장을 건너뜁니다.");
            return new SaveResult(false, List.of());
        }
        DisasterApiResponse response = parseResponse(raw);
        try {
            if (checkAPIFailure(response)) return new SaveResult(false, List.of());

            List<DisasterAlertDto> dtos = response.getBody();
            if (dtos == null || dtos.isEmpty()) {
                // 문자가 있다는데 하나도 읽지 못함 : 전부 파싱 실패했거나 body 형태가 바뀐 경우 (totalCount 3, 읽은 문자 0건 -> 실패)
                if (response.getTotalCount() > 0) {
                    log.warn("재난문자 응답의 totalCount 는 {}건인데 읽어낸 문자가 없습니다.", response.getTotalCount());
                    return new SaveResult(false, List.of());
                }
                log.info("재난문자 데이터가 없습니다.");
                return new SaveResult(true, List.of());
            }

            dtos.forEach(dto -> dto.setRegion(cleanRegionString(dto.getRegion())));

            List<Long> incomingSnList = dtos.stream()
                    .map(DisasterAlertDto::getSn)
                    .toList();

            List<Long> existingSnList = disasterAlertRepository.findExistingSn(incomingSnList);
            Set<Long> existingSnSet = new HashSet<>(existingSnList);

            List<DisasterAlert> newAlerts = dtos.stream()
                    .filter(dto -> !existingSnSet.contains(dto.getSn()))
                    .map(this::toEntity)
                    .toList();

            if (newAlerts.isEmpty()) {
                log.info("새로운 재난문자가 없습니다.");
                return new SaveResult(true, List.of());
            }

            attachAgencies(newAlerts);

            // 변경 - 충돌 시 무시
            List<Long> savedIds = new ArrayList<>();
            try {
                disasterAlertRepository.saveAll(newAlerts);
                savedIds = newAlerts.stream().map(DisasterAlert::getId).toList();
            } catch (Exception e) {
                // 중복 키 충돌 시 한 건씩 저장 시도
                for (DisasterAlert alert : newAlerts) {
                    try {
                        disasterAlertRepository.save(alert);
                        savedIds.add(alert.getId());
                    } catch (Exception ex) {
                        log.warn("중복 SN 건너뜀: {}", alert.getSn());
                    }
                }
            }
            log.info("재난문자 {}건 저장 완료", savedIds.size());
            updateWeatherHourlyRollup(newAlerts, new HashSet<>(savedIds));
            // 한 건씩 다시 저장하다 빠진 문자가 있으면 실패 (새 문자 2건, 저장 1건 -> false)
            return new SaveResult(savedIds.size() == newAlerts.size(), savedIds);
        } catch (Exception e) {
            log.error("재난문자 저장 중 오류 발생", e);
            return new SaveResult(false, List.of());
        }
    }

    /**
     * 새 알림들의 발신 기관을 지정한다(specs/007 R11). 배치당 해석 호출 1회, 표기가 없는 알림은 기관 null 로 둔다.
     *
     * <p>기관은 부가 정보라 해석이 실패해도 수집을 막지 않는다 — 기관 null 로 저장하고 warn 만 남긴다
     * (사람이 조치할 장애가 아니므로 error 가 아니다). 해석을 REQUIRES_NEW 로 격리한 이유: 같은 트랜잭션에 합류하면
     * 해석 안에서 난 예외가 공유 트랜잭션을 rollback-only 로 표시해, 여기서 예외를 삼켜도 saveData 커밋 때
     * UnexpectedRollbackException 으로 그 회차 알림이 통째로 사라진다. 대가: 바깥이 나중에 롤백돼도 기관·표기는
     * 남는다(다음 회차가 그대로 재사용하므로 무해), 해석 동안 커넥션을 하나 더 잠깐 쓴다.
     */
    private void attachAgencies(List<DisasterAlert> alerts) {
        try {
            Map<String, Agency> agencies = resolveAgenciesInNewTransaction(
                    alerts.stream().map(DisasterAlert::getMessage).toList());
            for (DisasterAlert alert : alerts) {
                if (alert.getMessage() == null) continue;
                SenderLabel.extract(alert.getMessage())
                        .map(agencies::get)
                        // 해석 트랜잭션은 이미 끝나 Agency 가 분리 상태다 — id 만으로 이 영속성 컨텍스트의 참조를 만들어 FK 에 쓴다
                        // getReference: id 만으로 참조(프록시)를 만든다.
                        // 이유: 기관은 끝난 다른 트랜잭션의 분리 상태 객체라 그대로 연결하지 않고 이 컨텍스트의 참조로 바꿔 쓰며,
                        // find 와 달리 SELECT 를 보내지 않아 기관 수만큼 조회가 늘지 않는다
                        .map(agency -> entityManager.getReference(Agency.class, agency.getId()))
                        .ifPresent(alert::assignAgency);
            }
        } catch (Exception e) {
            log.warn("발신 기관 해석 실패 — 이번 배치 {}건은 기관 없이 저장합니다: {}", alerts.size(), e.toString());
        }
    }

    /**
     * 해석을 별도 트랜잭션으로 실행한다. 두 수집 경로가 같은 새 표기를 동시에 등록하면 한쪽이 PK 충돌
     * (DataIntegrityViolationException)로 롤백되는데, 그때는 상대가 커밋한 표기를 보게 되므로 1회만 다시 시도한다.
     * 그래도 실패하거나 다른 예외면 호출한 쪽(attachAgencies)이 기관 없이 진행한다.
     */
    private Map<String, Agency> resolveAgenciesInNewTransaction(List<String> messages) {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        try {
            return template.execute(status -> agencyService.resolveByMessages(messages));
        } catch (DataIntegrityViolationException e) {
            log.info("발신 기관 동시 등록 충돌 — 한 번 다시 시도합니다: {}", e.getMostSpecificCause().getMessage());
            return template.execute(status -> agencyService.resolveByMessages(messages));
        }
    }

    /**
     * 공공데이터포털 응답 JSON 파싱 — saveData()와 initAllDisasterData() 양쪽에서 공유한다.
     * body 배열은 원소 단위로 파싱한다 — objectMapper.readValue로 통째로 매핑하면 원소 하나만
     * 이상해도(가끔 실제로 이상한 배열이 옴) 배열 전체가 실패해서 멀쩡한 나머지까지 다 날아갔다.
     * header/numOfRows/pageNo/totalCount 같은 메타데이터, 또는 최상위 구조 자체가 깨진 경우는
     * 여전히 복구 불가능한 실패로 보고 CustomException을 던진다 — 호출부(특히
     * initAllDisasterData의 페이지 루프)가 "저장 완료"로 잘못 보고하지 않도록 반드시 전파한다.
     */
    private DisasterApiResponse parseResponse(String raw) {
        JsonNode root;
        try {
            root = objectMapper.readTree(raw);
        } catch (JsonProcessingException e) {
            logParseFailure(raw, e);
            throw new CustomException(ErrorCode.JSON_PARSE_ERROR, "재난문자 응답 파싱 실패 (raw " + raw.length() + "자)");
        }
        if (!(root instanceof ObjectNode rootObject)) {
            log.error("재난문자 응답이 예상된 객체 형태가 아님 - raw {}자", raw.length());
            throw new CustomException(ErrorCode.JSON_PARSE_ERROR, "재난문자 응답이 객체 형태가 아님");
        }

        List<DisasterAlertDto> dtos = parseBodyElements(rootObject.path("body"));
        rootObject.set("body", objectMapper.createArrayNode()); // 메타데이터만 안전하게 변환하기 위해 원본 body는 비워둔다

        DisasterApiResponse response;
        try {
            response = objectMapper.treeToValue(rootObject, DisasterApiResponse.class);
        } catch (JsonProcessingException e) {
            logParseFailure(raw, e);
            throw new CustomException(ErrorCode.JSON_PARSE_ERROR, "재난문자 응답 파싱 실패 (raw " + raw.length() + "자)");
        }
        response.setBody(dtos);
        return response;
    }

    /**
     * body 배열 원소를 하나씩 파싱한다. 원소 하나가 깨져도 나머지는 계속 처리한다.
     * 실패한 원소들의 원문(JSON)은 응답 1건당 ERROR 로그 1개에 모아서 남긴다 — 원소마다 개별
     * ERROR를 찍으면 한 페이지에서 여러 건 실패 시 같은 내용의 ERROR 가 로그를 도배하기 때문에,
     * 건수와 무관하게 항상 1줄로 묶되 그 안에 실패한 원소 원문을 그대로 담는다
     * (최대 10건까지 미리보기 — 그 이상은 페이로드 비대화 방지를 위해 개수만 표기).
     */
    private List<DisasterAlertDto> parseBodyElements(JsonNode bodyNode) {
        // 2026-10-22 실측: 페이지에 따라 body가 배열이 아니라 {"items":[...]}로 한 번 더 감싸서
        // 오는 경우가 있다(공공API 쪽의 비일관된 응답 포맷 — 재현 조건 불명, 특정 pageNo에서만
        // 관찰됨). 감싸진 형태면 풀어서 그 안의 배열을 쓴다 — 안 그러면 이 페이지(최대 1000건)가
        // 통째로 조용히 누락된다.
        if (!bodyNode.isArray() && bodyNode.has("items") && bodyNode.path("items").isArray()) {
            bodyNode = bodyNode.path("items");
        }
        if (!bodyNode.isArray()) {
            if (!bodyNode.isMissingNode()) {
                log.warn("재난문자 응답 body가 배열이 아닙니다({}) - 빈 것으로 처리", bodyNode.getNodeType());
            }
            return List.of();
        }
        List<DisasterAlertDto> dtos = new ArrayList<>();
        List<String> failedItems = new ArrayList<>();
        for (JsonNode item : bodyNode) {
            try {
                dtos.add(objectMapper.treeToValue(item, DisasterAlertDto.class));
            } catch (JsonProcessingException e) {
                failedItems.add(item.toString());
            }
        }
        if (!failedItems.isEmpty()) {
            String failedAtKst = LocalDateTime.now(KST).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
            String preview = failedItems.size() > 10
                    ? String.join(" | ", failedItems.subList(0, 10)) + " ...(외 " + (failedItems.size() - 10) + "건 생략)"
                    : String.join(" | ", failedItems);
            log.error("재난문자 응답 원소 {}건 파싱 실패 - 해당 원소만 건너뛰고 나머지 {}건은 계속 처리함 (KST {}), 실패 원문: {}",
                    failedItems.size(), dtos.size(), failedAtKst, preview);
        }
        return dtos;
    }

    private void logParseFailure(String raw, JsonProcessingException e) {
        String failedAtKst = LocalDateTime.now(KST).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        String bodyPreview = raw.length() > 2000 ? raw.substring(0, 2000) + "...(이하 생략, 총 " + raw.length() + "자)" : raw;
        log.error("재난문자 응답 파싱 실패 - 실패 시각(KST): {}, 원본 응답: {}", failedAtKst, bodyPreview, e);
    }

    /**
     * 새로 저장된 alert들이 걸친 (시군구, 시간버킷) 조합만 추려 weather_hourly_correlation_rollup을
     * upsert 한다. 좁은 스코프(그 시간대만 재계산)라 저렴하다 — 전체 재집계가 아님.
     */
    private void updateWeatherHourlyRollup(List<DisasterAlert> newAlerts, Set<Long> savedIds) {
        record RollupKey(String districtCode, LocalDateTime bucketHour) {}

        Set<RollupKey> keys = newAlerts.stream()
                .filter(alert -> savedIds.contains(alert.getId()))
                .flatMap(alert -> alert.getDisasterAlertRegions().stream()
                        .map(region -> new RollupKey(
                                region.getId().getDistrictCode(),
                                alert.getCreatedAt().truncatedTo(java.time.temporal.ChronoUnit.HOURS))))
                .collect(Collectors.toSet());

        for (RollupKey key : keys) {
            try {
                weatherHourlyCorrelationRollupRepository.upsertFromAlerts(key.districtCode(), key.bucketHour());
            } catch (Exception e) {
                log.warn("weather_hourly_correlation_rollup upsert 실패: code={}, hour={}, err={}",
                        key.districtCode(), key.bucketHour(), e.getMessage());
            }
        }
    }

    private LocalDateTime parseDateTime(String str) {
        if (str.contains("-")) {
            str = str.replace("-", "/"); // "-"를 "/"로 변경
            str += " 00:00:00"; // 시간 정보가 없으면 기본값 추가
        }
        // 예: "2025/05/27 09:19:50.000000000" → "2025/05/27 09:19:50"
        if (str.contains(".")) {
            str = str.substring(0, str.indexOf(".")); // 소수점 이하 제거
        }
        return LocalDateTime.parse(str, DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss"));
    }

    private static boolean checkAPIFailure(DisasterApiResponse response) {
        if (!"00".equals(response.getHeader().getResultCode())) {
            log.warn("재난문자 API 응답 오류: {}", response.getHeader().getResultMsg());
            return true;
        }
        return false;
    }

    private DisasterAlert toEntity(DisasterAlertDto dto) {
        List<String> regionNames = resolveRegionNamesFromRaw(dto.getRegion());

        DisasterAlert alert = DisasterAlert.builder()
                .sn(dto.getSn())
                .message(dto.getMessage())
                .createdAt(parseDateTime(dto.getCreatedAt()))
                .emergencyLevel(dto.getEmergencyLevel() == null ? null : DisasterLevel.fromDescription(dto.getEmergencyLevel()))
                .disasterType(dto.getDisasterType())
                .modifiedDate(dto.getModifiedDate() == null ? null : parseDateTime(dto.getModifiedDate()))
                .originalRegion(dto.getRegion())
                .build();

        attachRegionCodes(alert, regionNames);

        return alert;
    }

    private List<String> resolveRegionNamesFromRaw(String rawRegion) {
        List<String> regionNames = new ArrayList<>(
                Arrays.stream(rawRegion.split(","))
                        .map(this::cleanRegionString)
                        .map(this::sanitizeRegionName)
                        .flatMap(Optional::stream)
                        .toList()
        );

        if (rawRegion.contains("임진강 수계지역(경기도 연천군,파주시),경기도 임진강")) {
            regionNames = new ArrayList<>(regionNames);
            regionNames.add("경기도 연천군");
            regionNames.add("경기도 파주시");
        }

        return regionNames;
    }

    private void attachRegionCodes(DisasterAlert alert, List<String> regionNames) {
        Set<String> attachedCodes = new HashSet<>();
        for (String regionName : regionNames) {
            List<LegalDistrict> legalDistricts = legalDistrictCache.get(regionName);// 캐시에서 법정동 조회

            if (legalDistricts.isEmpty()) {
                log.warn("법정동 데이터가 없습니다: {}", regionName);
                continue;
            }

            // 법정동이 여러 개일 경우 활성화된 법정동을 우선 선택
            LegalDistrict picked = (legalDistricts.size() > 1)
                    ? legalDistricts.stream()
                    .filter(ld -> ld.isActive() || "존재".equals(ld.getIsActiveString()))
                    .findFirst()
                    .orElse(legalDistricts.get(0))
                    : legalDistricts.get(0);

            String code = picked.getCode();
            if (!attachedCodes.add(code)) continue;
            alert.addRegionCode(code);
        }
    }

    /**
     * 법정동 매핑이 비어있는 기존 alert를 원본 지역명(originalRegion)으로 재처리한다.
     * 시도 개편 등으로 legal_district 코드가 갱신되기 전에 수집되어 매칭이 실패했던 데이터를
     * 사후 복구할 때 사용한다 (DisasterAlertRegionBackfillTool 참고).
     *
     * @return 새로 법정동이 매핑된 alert 수
     */
    @Transactional
    @EvictAllStatsCaches(condition = "#result > 0")  // 새로 매핑된 알림이 있을 때만
    public int remapMissingRegions(List<Long> alertIds) {
        List<DisasterAlert> targets = disasterAlertRepository.findAllById(alertIds).stream()
                .filter(alert -> alert.getDisasterAlertRegions().isEmpty())
                .filter(alert -> alert.getOriginalRegion() != null && !alert.getOriginalRegion().isBlank())
                .toList();

        List<DisasterAlert> updatedAlerts = new ArrayList<>();
        for (DisasterAlert alert : targets) {
            attachRegionCodes(alert, resolveRegionNamesFromRaw(alert.getOriginalRegion()));
            if (!alert.getDisasterAlertRegions().isEmpty()) {
                updatedAlerts.add(alert);
            }
        }

        if (!updatedAlerts.isEmpty()) {
            Set<Long> updatedIds = updatedAlerts.stream().map(DisasterAlert::getId).collect(Collectors.toSet());
            updateWeatherHourlyRollup(updatedAlerts, updatedIds);
        }

        return updatedAlerts.size();
    }

    // 입력: 쉼표로 이어진 지역 문자열 ("경기도 수원시 전체, 서울특별시") -> 출력: 앞뒤 공백과 끝의 "전체"를 뺀 문자열 ("경기도 수원시,서울특별시")
    private String cleanRegionString(String region) {
        return Arrays.stream(region.split(","))
                .map(String::trim)
                .map(r -> r.endsWith("전체") ? r.replace("전체", "").trim() : r)
                .collect(Collectors.joining(","));
    }

    /** 쉼표로 이미 분리된 지역명 하나에서 캐시에 존재하는 가장 긴 법정동 이름을 찾는다. */
    private Optional<String> sanitizeRegionName(String regionRaw) {
        // 지역이름 : "세종특별자치시 가람동 1동"
        List<String> tokens = Arrays.asList(removeDuplicatePrefix(regionRaw.trim()).split(" "));
        // 가장 긴 법정동 이름을 찾기 위해 뒤에서부터 검사
        for (int i = tokens.size(); i > 0; i--) {
            // 첫번째 candidate : "세종특별자치시 가람동 1동"
            // 두번째 candidate : "세종특별자치시 가람동"
            // 세번째 candidate : "세종특별자치시"
            String candidate = String.join(" ", tokens.subList(0, i));
            if (!legalDistrictCache.get(candidate).isEmpty()) {
                return Optional.of(candidate); // 법정동이 존재하면 반환
            }
        }
        return Optional.empty();
    }

    private String removeDuplicatePrefix(String input) {
        // 예: "세종특별자치시 세종특별자치시 가람동" → "세종특별자치시 가람동"
        String[] parts = input.split(" ");
        Set<String> seen = new LinkedHashSet<>();

        for (String part : parts) {
            seen.add(part); // LinkedHashSet: 중복 제거 + 순서 유지
        }

        return String.join(" ", seen);
    }

    /**
     * 재난문자 데이터를 초기화합니다.
     */
    public void initAllDisasterData() {
        try {
            // 1. 첫 번째 호출로 totalCount만 확인
            int numOfRows = 1000;
            int firstPage = 1;
            String raw = disasterOpenApiClient.fetchData(firstPage, numOfRows);
            if (raw == null || raw.isBlank()) {
                log.warn("initAllDisasterData: 첫 페이지 응답이 없습니다. 초기화를 중단합니다.");
                return;
            }
            DisasterApiResponse response = parseResponse(raw);

            if (checkAPIFailure(response)) return;
            if (response.getBody().isEmpty()) {
                log.warn("재난문자 데이터가 없습니다.");
                return;
            }

            int totalCount = response.getTotalCount();
            long existingCount = disasterAlertRepository.count();

            // 2. 이미 저장된 데이터 수와 같으면 중단
            if (totalCount == existingCount) {
                log.info("재난문자 데이터가 최신 상태입니다. 총 {}건", totalCount);
                return;
            }

            // 3. 저장 시작 (1000개 단위 페이지 순차 저장)
            int totalPages = (int) Math.ceil((double) totalCount / numOfRows);

            ExecutorService executor = Executors.newFixedThreadPool(10);
            List<CompletableFuture<Void>> futures = new ArrayList<>();
            // saveData()가 파싱 실패 시 예외를 던지므로 아래 catch에서 잡혀 실패로 집계된다 —
            // 그냥 "page 저장 완료"로 덮이지 않도록 실패 페이지 수를 세어 최종 요약에 반영한다.
            AtomicInteger failedPages = new AtomicInteger();

            for (int page = 1; page <= totalPages; page++) {
                final int currentPage = page;
                CompletableFuture<Void> future = CompletableFuture.runAsync(() -> {
                    try {
                        String pageRaw = disasterOpenApiClient.fetchData(currentPage, numOfRows);
                        if (pageRaw == null || pageRaw.isBlank()) {
                            log.warn("page {} 응답 없음, 건너뜀", currentPage);
                            return;
                        }
                        this.saveData(pageRaw);
                        log.info("page {} 저장 완료", currentPage);
                    } catch (Exception e) {
                        failedPages.incrementAndGet();
                        log.error("page {} 저장 오류: {}", currentPage, e.getMessage());
                    }
                }, executor);
                futures.add(future);
            }

            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
            executor.shutdown();
            if (failedPages.get() > 0) {
                log.error("재난문자 초기화 완료 - 목표 {}건, 실패 페이지 {}개(데이터 누락 가능)", totalCount, failedPages.get());
            } else {
                log.info("총 {}건 재난문자 초기화 완료", totalCount);
            }
        } catch (Exception e) {
            log.error("DisasterAlertService.initAllDisasterData() 오류 발생", e);
        }
    }

    // ============================================================================
    //  검색 / 조회 — 다국어 지원
    // ============================================================================

    /**
     * 재난문자 검색 (페이지네이션).
     *
     * @param lang 응답 언어 ("ko"/null = 한국어, "en"/"ja"/"zh" = 번역본)
     */
    public Page<DisasterAlertResponseDto> searchAlerts(AlertSearchRequest cond, Pageable pageable, String lang) {
        Page<DisasterAlert> result = disasterAlertRepository.searchAlerts(cond, pageable);

        // 1) 기본 한국어 DTO 변환
        List<DisasterAlert> alerts = result.getContent();
        List<DisasterAlertResponseDto> dtos = alerts.stream()
                .map(DisasterAlertResponseDto::from)
                .toList();

        // 2) 다국어 응답 후처리
        SupportedLanguage.fromRequestParam(lang).ifPresent(language ->
                applyTranslationsToList(alerts, dtos, language)
        );

        return new PageImpl<>(dtos, pageable, result.getTotalElements());
    }

    /**
     * 공식 + 사용자 제보 통합 검색 (페이지네이션).
     *
     * <p>USER 제보는 번역 시스템이 없으므로 OFFICIAL 항목만 번역 적용.
     */
    public Page<CombinedAlertResponse> searchCombined(AlertSearchRequest req, String source, Pageable pageable, String lang) {
        Page<CombinedAlertResponse> page = disasterAlertRepository.searchCombined(req, source, pageable);

        SupportedLanguage.fromRequestParam(lang).ifPresent(language ->
                applyTranslationsToCombined(page.getContent(), language)
        );

        return page;
    }

    @Cacheable(value = StatsCacheNames.SUMMARY, sync = true)
    public DisasterAlertStatResponse getStats(AlertSearchRequest request) {
        long total = disasterAlertRepository.countAlerts(request);
        List<DisasterAlertStatResponse.RegionStat> regionStats = disasterAlertRepository.countByRegion(request);
        List<DisasterAlertStatResponse.LevelStat> levelStats = disasterAlertRepository.countByLevel(request);
        List<DisasterAlertStatResponse.TypeStat> typeStats = disasterAlertRepository.countByType(request);
        return new DisasterAlertStatResponse(total, regionStats, levelStats, typeStats);
    }

    /**
     * 공식 재난문자 수를 오늘·최근 7일·전체로 세고, 호출 측이 같은 기간으로 센 사용자 제보 수와 합쳐 요약을 만든다.
     * <p>예: window=(12-24 0시, 12-18 0시) → 공식 문자는 12-24 이후 건수와 12-18 이후 건수를 센다
     */
    public DashboardSummaryResponse getDashboardSummary(
            DashboardWindow window, long todayUserCount, long weekUserCount, long totalUserCount) {
        long todayOfficial = disasterAlertRepository.countCreatedSince(window.todayStart());
        long weekOfficial = disasterAlertRepository.countCreatedSince(window.weekStart());
        long totalOfficial = disasterAlertRepository.count();
        long combined = totalOfficial + totalUserCount;
        return new DashboardSummaryResponse(
                todayOfficial, todayUserCount, weekOfficial, weekUserCount, totalUserCount, combined);
    }

    /**
     * 재난문자 상세 정보를 조회합니다.
     *
     * <p>다국어 동작:
     * <ul>
     *   <li>한국어 요청 ("ko"/null): 번역 필드 모두 null</li>
     *   <li>지원 언어 요청 ("en"/"ja"/"zh"): 캐시 없으면 번역 API 호출 → 저장 후 응답</li>
     * </ul>
     *
     * <p>메서드 레벨 {@code @Transactional}을 떼어냈다 — 번역 캐시 미스 시 안의
     * {@code translationService.ensureTranslated(...)}가 OpenAI를 호출하는데(네트워크, 수백
     * ms~수 초), 이 메서드 전체가 트랜잭션이면 그 호출 내내 DB 커넥션을 쥐고 있게 된다. 여기서
     * 쓰는 조회들({@code findById}, {@code legalDistrictNamesByAlertId} 등)은 모두 Spring Data가 호출마다 자체 트랜잭션을 열어주므로
     * 원자성 문제는 없다. DTO({@link DisasterAlertDetailDto})는 {@code alert}의 기본 컬럼
     * getter만 읽으므로(지연 로딩 연관관계 접근 없음) 트랜잭션 밖에서 변환해도
     * LazyInitializationException이 나지 않는다.
     */
    public DisasterAlertDetailDto getAlertDetail(Long id, String lang) {
        DisasterAlert alert = disasterAlertRepository.findById(id)
                .orElseThrow(() -> new CustomException(ErrorCode.DISASTER_ALERT_NOT_FOUND, "id=" + id));

        List<String> regionNames = disasterAlertRepository.legalDistrictNamesByAlertId(id);
        DisasterAlertDetailDto dto = new DisasterAlertDetailDto(alert, regionNames);
        dto.setEventId(alert.getEventId());

        SupportedLanguage.fromRequestParam(lang).ifPresent(language -> {
            // 1) 메시지/유형 번역 (없으면 lazy 번역 호출)
            translationService.ensureTranslated(id, language);
            translationRepository.findByIdAlertIdAndIdLanguageCode(id, language.getDbCode())
                    .ifPresent(t -> {
                        dto.setTranslatedMessage(t.getTranslatedMessage());
                        dto.setTranslatedDisasterType(t.getTranslatedDisasterType());
                    });

            // 2) 지역명 번역 (legal_district_translation 조회)
            //    요청 언어 → 영어 → 한국어 순서로 fallback.
            //    JA/ZH 시드가 없는 현재, 사용자는 한국어 대신 영어 지역명을 보게 된다.
            List<String> codes = disasterAlertRepository.legalDistrictCodesByAlertId(id);
            Map<String, String> codeToTranslated =
                    legalDistrictTranslationService.getTranslatedNamesWithEnglishFallback(codes, language.getDbCode());

            // 코드 순서대로 번역명을 매핑 (regionNames 와 codes 는 같은 순서로 정렬됨)
            List<String> translatedRegionNames = new ArrayList<>();
            for (int i = 0; i < codes.size(); i++) {
                String code = codes.get(i);
                String original = i < regionNames.size() ? regionNames.get(i) : null;
                translatedRegionNames.add(codeToTranslated.getOrDefault(code, original));
            }
            dto.setTranslatedRegionNames(translatedRegionNames);

            dto.setLanguage(language.getCode());
        });

        return dto;
    }

    /**
     * 최신 재난문자 N건을 조회합니다.
     *
     * <p>{@link #getAlertDetail}과 같은 이유로 메서드 레벨 {@code @Transactional}을 떼어냈다 —
     * {@code applyTranslationsToLatest}가 부르는 lazy 배치 번역이 OpenAI를 여러 번 호출할 수
     * 있는데, 그 전부를 하나의 DB 트랜잭션 안에 묶어 두면 호출 수만큼 커넥션을 더 오래 쥐게
     * 된다. {@code latestAlerts}는 DTO 프로젝션 쿼리라 지연 로딩 연관관계가 없다.
     *
     * @param lang 응답 언어 ("ko"/null = 한국어, "en"/"ja"/"zh" = 번역본)
     */
    public List<LatestAlertResponse> getLatestAlert(int limit, String lang) {
        List<LatestAlertResponse> alerts = disasterAlertRepository.latestAlerts(PageRequest.of(0, limit));

        SupportedLanguage.fromRequestParam(lang).ifPresent(language ->
                applyTranslationsToLatest(alerts, language)
        );

        return alerts;
    }

    @Transactional(readOnly = true)
    @Cacheable(value = StatsCacheNames.SIDO, sync = true)
    public List<DisasterAlertStatResponse.RegionStat> countBySido(AlertSearchRequest request) {
        List<DisasterAlertStatResponse.RegionStat> regionStats = disasterAlertRepository.getStatsSido(request);
        log.info("지역별 재난문자 통계: {}", regionStats);
        return regionStats;
    }

    @Cacheable(value = StatsCacheNames.SIGUNGU, sync = true)
    public List<DisasterAlertStatResponse.RegionStat> countBySigungu(AlertSearchRequest request) {
        return disasterAlertRepository.getStatsSigungu(request);
    }

    @Cacheable(value = StatsCacheNames.SIGUNGU_BREAKDOWN, sync = true)
    public List<DisasterAlertStatResponse.RegionLevelStat> countBySigunguBreakdown(AlertSearchRequest request) {
        return disasterAlertRepository.getStatsSigunguBreakdown(request);
    }

    /** 법정동 코드(시군구 5자리 / 읍면동 8자리) 기준 건수 — 대시보드 지도 시군구·읍면동 보기용. */
    @Transactional(readOnly = true)
    @Cacheable(value = StatsCacheNames.REGION_CODE, sync = true)
    public List<DisasterAlertStatResponse.RegionCodeStat> countByRegionCode(AlertSearchRequest request, RegionCodeUnit unit) {
        return disasterAlertRepository.getStatsByRegionCode(request, unit);
    }

    @Cacheable(value = StatsCacheNames.DAILY, sync = true)
    public List<DisasterAlertStatResponse.DailyStat> countByDate(AlertSearchRequest request) {
        return disasterAlertRepository.getStatsByDate(request);
    }

    @Cacheable(value = StatsCacheNames.HOURLY, sync = true)
    public List<DisasterAlertStatResponse.HourlyStat> countByHour(AlertSearchRequest request) {
        return disasterAlertRepository.getStatsByHour(request);
    }

    @Cacheable(value = StatsCacheNames.MONTHLY_TYPE, sync = true)
    public List<DisasterAlertStatResponse.MonthlyTypeStat> countByMonthType(AlertSearchRequest request) {
        return disasterAlertRepository.getStatsByMonthType(request);
    }

    @Cacheable(value = StatsCacheNames.DAILY_TYPE, sync = true)
    public List<DisasterAlertStatResponse.MonthlyTypeStat> countByDateType(AlertSearchRequest request) {
        return disasterAlertRepository.getStatsByDateType(request);
    }

    @Cacheable(value = StatsCacheNames.WEATHER_CORRELATION, sync = true)
    public List<WeatherCorrelationDto> getWeatherCorrelation(AlertSearchRequest request) {
        return disasterAlertRepository.getWeatherCorrelation(request);
    }

    @Cacheable(value = StatsCacheNames.WEATHER_BY_TYPE, sync = true)
    public List<WeatherTypeStatDto> getWeatherByType(AlertSearchRequest request) {
        return disasterAlertRepository.getWeatherByType(request);
    }

    @Cacheable(value = StatsCacheNames.WEATHER_BY_SIDO, sync = true)
    public List<WeatherRegionStatDto> getWeatherBySido(AlertSearchRequest request) {
        return disasterAlertRepository.getWeatherBySido(request);
    }

    @Cacheable(value = StatsCacheNames.WEATHER_BY_SIGUNGU, sync = true)
    public List<WeatherRegionStatDto> getWeatherBySigungu(AlertSearchRequest request) {
        return disasterAlertRepository.getWeatherBySigungu(request);
    }

    @Cacheable(value = StatsCacheNames.WEATHER_HOURLY_CORRELATION, sync = true)
    public List<WeatherCorrelationDto> getWeatherHourlyCorrelation(AlertSearchRequest request) {
        return disasterAlertRepository.getWeatherHourlyCorrelation(request);
    }

    @Cacheable(value = StatsCacheNames.WEATHER_HOURLY_BY_TYPE, sync = true)
    public List<WeatherTypeStatDto> getWeatherHourlyByType(AlertSearchRequest request) {
        return disasterAlertRepository.getWeatherHourlyByType(request);
    }

    @Cacheable(value = StatsCacheNames.WEATHER_HOURLY_BY_SIDO, sync = true)
    public List<WeatherRegionStatDto> getWeatherHourlyBySido(AlertSearchRequest request) {
        return disasterAlertRepository.getWeatherHourlyBySido(request);
    }

    @Cacheable(value = StatsCacheNames.WEATHER_HOURLY_BY_SIGUNGU, sync = true)
    public List<WeatherRegionStatDto> getWeatherHourlyBySigungu(AlertSearchRequest request) {
        return disasterAlertRepository.getWeatherHourlyBySigungu(request);
    }

    public Optional<AlertWeatherDto> getAlertWeather(Long alertId) {
        return disasterAlertRepository.getAlertWeather(alertId);
    }

    // ============================================================================
    //  다국어 응답 — 내부 헬퍼
    // ============================================================================

    /**
     * 검색 결과 페이지에 번역을 일괄 적용 (entity 기반).
     *
     * <p>흐름:
     * <ol>
     *   <li>누락된 (alertId, lang) 조합을 OpenAI 로 일괄 번역 (lazy)</li>
     *   <li>번역 결과를 Map 으로 조회</li>
     *   <li>법정동 코드들을 legal_district_translation 에서 일괄 조회</li>
     *   <li>각 DTO 에 번역 필드 채우기</li>
     * </ol>
     */
    private void applyTranslationsToList(List<DisasterAlert> alerts, List<DisasterAlertResponseDto> dtos, SupportedLanguage language) {
        if (alerts.isEmpty()) return;

        List<Long> alertIds = alerts.stream().map(DisasterAlert::getId).toList();

        // 1) 누락된 항목 lazy 번역
        translationService.ensureTranslatedBatch(alertIds, language);

        // 2) 번역 Map 조회
        Map<Long, com.disaster.alert.alertapi.domain.disasteralert.model.DisasterAlertTranslation> translationMap =
                translationRepository.findByIdAlertIdInAndIdLanguageCode(alertIds, language.getDbCode())
                        .stream()
                        .collect(Collectors.toMap(t -> t.getId().getAlertId(), t -> t));

        // 3) 법정동 코드 일괄 수집 + 번역 조회 (요청 언어 → 영어 → 한국어 순서로 fallback)
        Set<String> allCodes = alerts.stream()
                .flatMap(a -> Optional.ofNullable(a.getDisasterAlertRegions()).orElse(List.of()).stream())
                .map(r -> r.getLegalDistrict().getCode())
                .collect(Collectors.toSet());
        Map<String, String> codeToTranslated = legalDistrictTranslationService.getTranslatedNamesWithEnglishFallback(
                new ArrayList<>(allCodes), language.getDbCode());

        // 4) DTO 에 적용
        for (int i = 0; i < alerts.size(); i++) {
            DisasterAlert alert = alerts.get(i);
            DisasterAlertResponseDto dto = dtos.get(i);

            // 메시지/유형
            var t = translationMap.get(alert.getId());
            if (t != null) {
                dto.setTranslatedMessage(t.getTranslatedMessage());
                dto.setTranslatedDisasterType(t.getTranslatedDisasterType());
            }

            // 지역명
            List<String> translatedRegionNames = Optional.ofNullable(alert.getDisasterAlertRegions()).orElse(List.of())
                    .stream()
                    .map(r -> {
                        String code = r.getLegalDistrict().getCode();
                        String original = r.getLegalDistrict().getName();
                        return codeToTranslated.getOrDefault(code, original);
                    })
                    .toList();
            dto.setTranslatedRegionNames(translatedRegionNames);

            dto.setLanguage(language.getCode());
        }
    }

    /**
     * 통합 검색 결과에 번역을 일괄 적용.
     * OFFICIAL 항목만 번역, USER 항목은 한국어 그대로.
     */
    private void applyTranslationsToCombined(List<CombinedAlertResponse> items, SupportedLanguage language) {
        // OFFICIAL ID 추출
        List<Long> officialIds = items.stream()
                .filter(i -> i.getSource() == CombinedAlertResponse.Source.OFFICIAL)
                .map(CombinedAlertResponse::getId)
                .toList();

        if (officialIds.isEmpty()) return;

        // 1) lazy 번역
        translationService.ensureTranslatedBatch(officialIds, language);

        // 2) 번역 Map
        Map<Long, com.disaster.alert.alertapi.domain.disasteralert.model.DisasterAlertTranslation> translationMap =
                translationRepository.findByIdAlertIdInAndIdLanguageCode(officialIds, language.getDbCode())
                        .stream()
                        .collect(Collectors.toMap(t -> t.getId().getAlertId(), t -> t));

        // 3) 지역명 번역 — 일괄 (alertId, code) 쌍 조회
        Map<Long, List<String>> alertIdToCodes = new HashMap<>();
        for (Object[] row : disasterAlertRepository.findAlertIdAndCodePairs(officialIds)) {
            Long alertId = (Long) row[0];
            String code = (String) row[1];
            alertIdToCodes.computeIfAbsent(alertId, k -> new ArrayList<>()).add(code);
        }

        Set<String> allCodes = alertIdToCodes.values().stream()
                .flatMap(List::stream)
                .collect(Collectors.toSet());
        // 요청 언어 → 영어 → 한국어 순서로 fallback
        Map<String, String> codeToTranslated = legalDistrictTranslationService.getTranslatedNamesWithEnglishFallback(
                new ArrayList<>(allCodes), language.getDbCode());

        // 4) DTO 적용
        for (CombinedAlertResponse item : items) {
            if (item.getSource() != CombinedAlertResponse.Source.OFFICIAL) continue;

            var t = translationMap.get(item.getId());
            if (t != null) {
                item.setTranslatedMessage(t.getTranslatedMessage());
                item.setTranslatedDisasterType(t.getTranslatedDisasterType());
            }

            List<String> codes = alertIdToCodes.getOrDefault(item.getId(), List.of());
            List<String> originalNames = Optional.ofNullable(item.getRegionNames()).orElse(List.of());
            List<String> translatedRegionNames = new ArrayList<>();
            for (int i = 0; i < codes.size(); i++) {
                String code = codes.get(i);
                String original = i < originalNames.size() ? originalNames.get(i) : null;
                translatedRegionNames.add(codeToTranslated.getOrDefault(code, original));
            }
            item.setTranslatedRegionNames(translatedRegionNames);

            item.setLanguage(language.getCode());
        }
    }

    /**
     * 최신 재난문자 목록에 번역을 일괄 적용.
     *
     * <p>topRegion 은 첫 번째 법정동 코드를 사용해 번역 (legal_district_translation).
     * 번역이 없으면 원본 한국어 유지.
     */
    private void applyTranslationsToLatest(List<LatestAlertResponse> alerts, SupportedLanguage language) {
        if (alerts.isEmpty()) return;

        List<Long> alertIds = alerts.stream().map(LatestAlertResponse::getId).toList();

        // 1) lazy 번역
        translationService.ensureTranslatedBatch(alertIds, language);

        // 2) 번역 Map
        Map<Long, com.disaster.alert.alertapi.domain.disasteralert.model.DisasterAlertTranslation> translationMap =
                translationRepository.findByIdAlertIdInAndIdLanguageCode(alertIds, language.getDbCode())
                        .stream()
                        .collect(Collectors.toMap(t -> t.getId().getAlertId(), t -> t));

        // 3) 지역명 번역 — (alertId → 첫 코드) 매핑
        Map<Long, String> alertIdToFirstCode = new HashMap<>();
        for (Object[] row : disasterAlertRepository.findAlertIdAndCodePairs(alertIds)) {
            Long alertId = (Long) row[0];
            String code = (String) row[1];
            // 가장 먼저 매칭된 코드만 사용 (대표 지역)
            alertIdToFirstCode.putIfAbsent(alertId, code);
        }
        Set<String> allCodes = new HashSet<>(alertIdToFirstCode.values());
        // 요청 언어 → 영어 → 한국어 순서로 fallback
        Map<String, String> codeToTranslated = legalDistrictTranslationService.getTranslatedNamesWithEnglishFallback(
                new ArrayList<>(allCodes), language.getDbCode());

        // 4) DTO 적용
        for (LatestAlertResponse alert : alerts) {
            var t = translationMap.get(alert.getId());
            if (t != null) {
                alert.setTranslatedMessage(t.getTranslatedMessage());
                alert.setTranslatedDisasterType(t.getTranslatedDisasterType());
            }

            String firstCode = alertIdToFirstCode.get(alert.getId());
            if (firstCode != null) {
                alert.setTranslatedTopRegion(
                        codeToTranslated.getOrDefault(firstCode, alert.getTopRegion())
                );
            } else {
                alert.setTranslatedTopRegion(alert.getTopRegion());
            }

            alert.setLanguage(language.getCode());
        }
    }

    /**
     * id 목록의 알림 요약(id, 원문, 발송 시각, 유형)을 한 번에 읽는다. 관리자 평가 셋 라벨 화면이 한 페이지의
     * 원문을 채울 때 쓴다(다른 맥락이 알림 저장소를 직접 주입하지 않게 이 service 를 거친다).
     * 없는 알림은 결과에 없다 — 호출한 쪽이 "원문 없음"으로 처리한다. 빈 목록이면 쿼리하지 않는다.
     */
    @Transactional(readOnly = true)
    public List<AlertSummaryDto> findAlertSummaries(Collection<Long> alertIds) {
        // 1) 빈 IN () 절은 DB 마다 다르게 동작하므로 쿼리 자체를 건너뛴다
        if (alertIds.isEmpty()) {
            return List.of();
        }
        return disasterAlertRepository.findSummariesByIds(alertIds);
    }
}
