package com.disaster.alert.alertapi.domain.disasteralert.repository;

import com.disaster.alert.alertapi.domain.disasteralert.dto.*;
import com.disaster.alert.alertapi.domain.weather.model.QWeatherDailySummary;
import com.disaster.alert.alertapi.domain.weather.model.QWeatherHourlyCorrelationRollup;
import com.disaster.alert.alertapi.domain.weather.model.QWeatherObservation;
import com.disaster.alert.alertapi.domain.disasteralert.model.DisasterAlert;
import com.disaster.alert.alertapi.domain.disasteralert.model.DisasterLevel;
import com.disaster.alert.alertapi.domain.disasteralert.model.QDisasterAlertRegion;
import com.disaster.alert.alertapi.domain.disasteralert.model.RegionAlertCounts;
import com.disaster.alert.alertapi.domain.disasteralert.model.RegionAlertCounts.Region;
import com.disaster.alert.alertapi.domain.disasteralert.model.RegionCodeUnit;
import com.disaster.alert.alertapi.domain.legaldistrict.model.QLegalDistrict;
import com.disaster.alert.alertapi.domain.useralert.model.QUserDisasterAlert;
import com.disaster.alert.alertapi.domain.useralert.model.QUserDisasterAlertRegion;
import com.disaster.alert.alertapi.domain.useralert.model.UserDisasterAlert;
import com.querydsl.core.BooleanBuilder;
import com.querydsl.core.Tuple;
import com.querydsl.core.types.Projections;
import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.core.types.dsl.CaseBuilder;
import com.querydsl.core.types.dsl.DateTemplate;
import com.querydsl.core.types.dsl.DateTimePath;
import com.querydsl.core.types.dsl.DateTimeTemplate;
import com.querydsl.core.types.dsl.Expressions;
import com.querydsl.core.types.dsl.NumberExpression;
import com.querydsl.core.types.dsl.NumberPath;
import com.querydsl.core.types.dsl.StringExpression;
import com.querydsl.core.types.dsl.StringPath;
import com.querydsl.core.types.dsl.StringTemplate;
import com.querydsl.jpa.JPAExpressions;
import com.querydsl.jpa.impl.JPAQueryFactory;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

import static com.disaster.alert.alertapi.domain.disasteralert.model.QDisasterAlert.disasterAlert;
import static com.disaster.alert.alertapi.domain.disasteralert.model.QDisasterAlertRegion.disasterAlertRegion;
import static com.disaster.alert.alertapi.domain.legaldistrict.model.QLegalDistrict.legalDistrict;

@RequiredArgsConstructor
@Slf4j
public class DisasterAlertRepositoryImpl implements DisasterAlertRepositoryCustom {
    private final JPAQueryFactory queryFactory;

    /**
     * 재난문자 검색
     *
     * @param cond     검색 조건
     * @param pageable 페이지 정보
     * @return 검색 결과 페이지
     */
    @Override
    public Page<DisasterAlert> searchAlerts(AlertSearchRequest cond, Pageable pageable) {
        // 1) 페이지 ID만 먼저 가져오기
        List<Long> ids = queryFactory
                .select(disasterAlert.id)
                .from(disasterAlert)
                .where(byAlertCondition(cond))
                .orderBy(disasterAlert.createdAt.desc())
                .offset(pageable.getOffset())
                .limit(pageable.getPageSize())
                .fetch();

        log.info(ids.size() + " alerts found for condition: " + cond);

        // 2) ID IN으로 필요한 행만 연관까지 한 번에 로드 (fetch join + distinct)
        List<DisasterAlert> contents = queryFactory
                .selectFrom(disasterAlert)
                .leftJoin(disasterAlert.disasterAlertRegions, disasterAlertRegion).fetchJoin()
                .leftJoin(disasterAlertRegion.legalDistrict, legalDistrict).fetchJoin()
                .where(disasterAlert.id.in(ids))
                .distinct()
                .fetch();

        // 3) 원래 페이지 순서 유지 (ids 순서대로 재정렬)
        Map<Long, DisasterAlert> byId = contents.stream()
                .collect(Collectors.toMap(DisasterAlert::getId, it -> it));
        List<DisasterAlert> ordered = ids.stream()
                .map(byId::get)
                .filter(Objects::nonNull)
                .collect(Collectors.toList());

        // 4) total
        long total = this.countAlertsDistinct(cond);

        return new PageImpl<>(ordered, pageable, total);
    }

    @Override
    public long countAlerts(AlertSearchRequest request) {
        return queryFactory
                .select(disasterAlert.id.countDistinct())
                .from(disasterAlert)
                .where(byAlertCondition(request))
                .fetchOne();
    }

    @Transactional(readOnly = true)
    public long countAlertsDistinct(AlertSearchRequest c) {
        return queryFactory
                .select(disasterAlert.id.countDistinct())
                .from(disasterAlert)
                .where(byAlertCondition(c))
                .fetchOne();
    }

    @Override
    public List<DisasterAlertStatResponse.RegionStat> countByRegion(AlertSearchRequest request) {
        // legal_district.name 대신 name_collate_c(V118)로 그룹핑/정렬한다 — 값은 name과
        // 동일하지만 컬럼 타입에 COLLATE "C"(바이트 비교)가 박혀있다. name 그대로 쓰면 DB 기본
        // collation(en_US.utf8, 로케일 인식 비교) 때문에 69,027행 조인 기준 EXPLAIN ANALYZE
        // 실측 4,921ms인데, 이 컬럼으로는 108.6ms(약 45배) — 컬럼 자체가 이미 그 collation을
        // 가지므로 쿼리에 별도 표현식이 필요 없다(HQL의 `collate` 구문 미지원, 커스텀 도메인
        // CAST 미인식, SQL 함수는 collation을 잃는 문제를 각각 실측으로 확인하고 이 방식으로
        // 정착 — V118 마이그레이션 주석 참고). 이 쿼리는 1차 정렬키가 count DESC라 이름 비교는
        // 동점자 타이브레이커로만 쓰여 정렬 순서 체감 영향이 작다.
        StringPath nameCollateC = legalDistrict.nameCollateC;

        return queryFactory
                .select(Projections.constructor(DisasterAlertStatResponse.RegionStat.class,
                        nameCollateC,
                        disasterAlert.id.countDistinct()
                ))
                .from(disasterAlert)
                .join(disasterAlert.disasterAlertRegions, disasterAlertRegion)
                .join(disasterAlertRegion.legalDistrict, legalDistrict)
                .where(
                        byAlertCondition(request),
                        regionFilterOnJoin(request)
                )
                .groupBy(nameCollateC)
                .orderBy(disasterAlert.id.countDistinct().desc(), nameCollateC.asc())
                .fetch();
    }

    @Override
    public List<DisasterAlertStatResponse.TypeStat> countByType(AlertSearchRequest request) {
        BooleanBuilder where = byAlertCondition(request);

        return queryFactory
                .select(Projections.constructor(DisasterAlertStatResponse.TypeStat.class,
                        disasterAlert.disasterType,
                        disasterAlert.id.countDistinct()))
                .from(disasterAlert)
                .where(where, disasterAlert.disasterType.isNotNull())
                .groupBy(disasterAlert.disasterType)
                .orderBy(disasterAlert.id.countDistinct().desc(), disasterAlert.disasterType.asc())
                .fetch();
    }

    @Override
    public List<DisasterAlertStatResponse.LevelStat> countByLevel(AlertSearchRequest request) {
        BooleanBuilder where = byAlertCondition(request);

        return queryFactory
                .select(Projections.constructor(DisasterAlertStatResponse.LevelStat.class,
                        disasterAlert.emergencyLevel,
                        disasterAlert.id.countDistinct()))
                .from(disasterAlert)
                .where(where, disasterAlert.emergencyLevel.isNotNull())
                .groupBy(disasterAlert.emergencyLevel)
                .orderBy(disasterAlert.id.countDistinct().desc(), disasterAlert.emergencyLevel.asc())
                .fetch();
    }

    @Override
    public List<DisasterAlertStatResponse.RegionStat> getStatsSido(AlertSearchRequest request) {
        // sidoCodeExpr()/sidoNameByCode() 참고 — getWeatherBySido와 동일한 이유로
        // legalDistrict.name을 regexp_replace/split_part로 파싱하는 대신 코드 prefix로 그룹핑
        StringTemplate sido = sidoCodeExpr();

        List<Tuple> rows = queryFactory
                .select(sido, disasterAlert.id.countDistinct())
                .from(disasterAlert)
                .join(disasterAlert.disasterAlertRegions, disasterAlertRegion)
                .join(disasterAlertRegion.legalDistrict, legalDistrict)
                .where(
                        byAlertCondition(request),     // 이미 쓰고 있는 공통 조건 (EXISTS 포함)
                        regionFilterOnJoin(request)    // 지역 필터를 조인 대상에 적용하는 보조 조건
                )
                .groupBy(sido)
                .fetch();

        Map<String, String> sidoNames = sidoNameByCode();
        return rows.stream()
                .map(t -> new DisasterAlertStatResponse.RegionStat(
                        sidoNames.getOrDefault(t.get(0, String.class), t.get(0, String.class)),
                        t.get(1, Long.class)))
                .sorted(Comparator.comparingLong(DisasterAlertStatResponse.RegionStat::getCount).reversed()
                        .thenComparing(DisasterAlertStatResponse.RegionStat::getRegion))
                .collect(Collectors.toList());
    }

    @Override
    public List<DisasterAlertStatResponse.RegionStat> getStatsSigungu(AlertSearchRequest request) {
        StringExpression sigungu = sigunguExpr();

        return queryFactory
                .select(Projections.constructor(DisasterAlertStatResponse.RegionStat.class,
                        sigungu,
                        disasterAlert.id.countDistinct()
                ))
                .from(disasterAlert)
                .join(disasterAlert.disasterAlertRegions, disasterAlertRegion)
                .join(disasterAlertRegion.legalDistrict, legalDistrict)
                .where(
                        byAlertCondition(request),
                        regionFilterOnJoin(request)
                )
                .groupBy(sigungu)
                .orderBy(disasterAlert.id.countDistinct().desc(), sigungu.asc())
                .fetch();
    }

    /**
     * 지도 구역(시군구·읍면동)별 재난문자 건수를 많은 순으로 돌려준다.
     *
     * <p>request : {@link AlertSearchRequest}(region, districtCode, startDate, endDate, type, level, keyword)
     * <p>unit : 건수를 셀 구역 단위 (SIGUNGU, EMD)
     *
     * <p>(request, unit) -> [(구역 코드, 건수)]
     * <p>1. 조회 : 조건에 맞는 문자 -> 법정동별 문자 id 묶음 (시도 전체 문자는 제외)
     * <p>2. 구역 : 법정동 표 -> 건수를 셀 구역 목록
     * <p>3. 집계 : {@link RegionAlertCounts} 의 구역별 건수 -> 건수 내림차순
     * <p>예 : "파주시 전체" 문자 1건, EMD -> 파주시 읍면동마다 1건
     *
     * <p>자바에서 세는 이유 : SQL 에서 읍면동을 조인하면 전체 단위 문자가 읍면동 수만큼 불어난다 (148만 행·약 1.4초 -> id 만 조회 약 30ms)
     */
    @Override
    public List<DisasterAlertStatResponse.RegionCodeStat> getStatsByRegionCode(AlertSearchRequest request, RegionCodeUnit unit) {
        // belowSido : 시도 전체가 아닌 법정동 조건, 시도 전체는 어느 구역에도 넣지 않는다 (4100000000 제외)
        BooleanExpression belowSido = legalDistrict.code.substring(2, 5).ne("000");
        // regionName : 한 번만 만드는 지역 이름 조건 ("경기도 파주시")
        BooleanExpression regionName = regionNameOf(request);

        // region : 다중 지역 판별에 쓰는 지역 행 (바깥 조인의 disasterAlertRegion 과 별칭을 나눈다)
        QDisasterAlertRegion region = new QDisasterAlertRegion("regionOfAlert");
        // hasManyRegions : 지역이 2개 이상인 문자인지 가르는 DB 조건
        // true : 지역끼리 겹칠 수 있어 문자 id 를 가져와 중복 제거, false : 겹칠 일이 없어 DB 에서 센다
        // 문자 하나씩 기본키로 찾는다. 전체 지역 표를 묶어 세면 기간이 짧아도 느려진다
        BooleanExpression hasManyRegions = JPAExpressions
                .selectOne()
                .from(region)
                .where(
                        region.id.alertId.eq(disasterAlert.id),
                        region.id.districtCode.ne(disasterAlertRegion.id.districtCode))
                .exists();

        // singleCounts : 지역 1개 문자의 법정동별 건수 ({Region(4148000000, "경기도 파주시") = 2})
        Map<Region, Long> singleCounts = queryFactory
                .select(legalDistrict.code, legalDistrict.name, disasterAlert.count())
                .from(disasterAlert)
                .join(disasterAlert.disasterAlertRegions, disasterAlertRegion)
                .join(disasterAlertRegion.legalDistrict, legalDistrict)
                .where(
                        byAlertCondition(request, regionName),
                        regionFilterOnJoin(request, regionName),
                        belowSido,
                        hasManyRegions.not()
                )
                .groupBy(legalDistrict.code, legalDistrict.name)
                .fetch().stream()
                .collect(Collectors.toMap(
                        row -> new Region(row.get(legalDistrict.code), row.get(legalDistrict.name)),
                        row -> row.get(disasterAlert.count())));

        // alertIds : 지역 여러 개 문자의 법정동별 문자 id 묶음 ({Region(4148000000, "경기도 파주시") = [170001, 170002]})
        // (4148000000, 170001), (4148000000, 170002) -> 4148000000 = [170001, 170002]
        Map<Region, Set<Long>> alertIds = queryFactory
                .select(legalDistrict.code, legalDistrict.name, disasterAlert.id)
                .from(disasterAlert)
                .join(disasterAlert.disasterAlertRegions, disasterAlertRegion)
                .join(disasterAlertRegion.legalDistrict, legalDistrict)
                .where(
                        byAlertCondition(request, regionName),
                        regionFilterOnJoin(request, regionName),
                        belowSido,
                        hasManyRegions
                )
                .fetch().stream()
                .collect(Collectors.groupingBy(
                        row -> new Region(row.get(legalDistrict.code), row.get(legalDistrict.name)),
                        Collectors.mapping(row -> row.get(disasterAlert.id), Collectors.toSet())));

        // isUnit : 지금 지도 단계에서 건수를 매길 지역만 고르는 DB 조건
        // true : 건수를 매길 지역, false : 이 단계에서 건수를 매기지 않는 지역
        // unit 이 SIGUNGU -> 시·군·구가 true (장안구 true, 파장동 false), EMD -> 읍면동이 true (장안구 false, 파장동 true)
        BooleanExpression isUnit = unit == RegionCodeUnit.SIGUNGU
                ? isWholeSigungu()
                : legalDistrict.code.substring(5, 8).ne("000").and(legalDistrict.code.endsWith("00")); // 시군구 전체와 리 제외
        // targets : 건수를 셀 구역 목록 ([Region(4111100000, "경기도 수원시 장안구")])
        List<Region> targets = queryFactory
                .select(Projections.constructor(Region.class, legalDistrict.code, legalDistrict.name))
                .from(legalDistrict)
                .where(
                        legalDistrict.isActive.isTrue(),
                        isUnit,
                        regionFilterOnJoin(request, regionName) // 필터에 맞지 않는 구역에 행이 새로 생기지 않게 한다
                )
                .fetch();

        // 집계 : {41111=2, 41113=1} -> [(41111, 2), (41113, 1)], 건수 내림차순, 같으면 코드순
        return RegionAlertCounts.count(singleCounts, alertIds, targets, unit).entrySet().stream()
                .map(e -> new DisasterAlertStatResponse.RegionCodeStat(e.getKey(), e.getValue()))
                .sorted(Comparator.comparingLong(DisasterAlertStatResponse.RegionCodeStat::getCount).reversed()
                        .thenComparing(DisasterAlertStatResponse.RegionCodeStat::getCode))
                .toList();
    }

    /**
     * {@link #getStatsSigungu}를 level별로 4번(전체+LEVEL_1/2/3) 호출하던 프론트 패턴을
     * 한 쿼리로 대체하기 위한 breakdown 버전. WHERE절 대신 SELECT의 조건부 countDistinct로
     * level별 집계를 함께 뽑는다 — region-legalDistrict join의 fan-out 때문에 SUM(CASE)이 아니라
     * countDistinct(CASE WHEN ... THEN id)를 써야 기존 level 필터 쿼리와 동일한 결과가 나온다.
     */
    @Override
    public List<DisasterAlertStatResponse.RegionLevelStat> getStatsSigunguBreakdown(AlertSearchRequest request) {
        // breakdown은 항상 전체 레벨을 함께 반환해야 하므로, 호출자가 level을 실어 보내더라도 무시한다.
        // 받은 객체는 /stats 캐시의 키라 바꾸지 않고 복사본을 쓴다.
        AlertSearchRequest allLevels = request.toBuilder().level(null).build();

        StringExpression sigungu = sigunguExpr();

        NumberExpression<Long> level1Count = new CaseBuilder()
                .when(disasterAlert.emergencyLevel.eq(DisasterLevel.LEVEL_1)).then(disasterAlert.id)
                .otherwise((Long) null)
                .countDistinct();
        NumberExpression<Long> level2Count = new CaseBuilder()
                .when(disasterAlert.emergencyLevel.eq(DisasterLevel.LEVEL_2)).then(disasterAlert.id)
                .otherwise((Long) null)
                .countDistinct();
        NumberExpression<Long> level3Count = new CaseBuilder()
                .when(disasterAlert.emergencyLevel.eq(DisasterLevel.LEVEL_3)).then(disasterAlert.id)
                .otherwise((Long) null)
                .countDistinct();

        return queryFactory
                .select(Projections.constructor(DisasterAlertStatResponse.RegionLevelStat.class,
                        sigungu,
                        disasterAlert.id.countDistinct(),
                        level1Count,
                        level2Count,
                        level3Count
                ))
                .from(disasterAlert)
                .join(disasterAlert.disasterAlertRegions, disasterAlertRegion)
                .join(disasterAlertRegion.legalDistrict, legalDistrict)
                .where(
                        byAlertCondition(allLevels),
                        regionFilterOnJoin(allLevels)
                )
                .groupBy(sigungu)
                .orderBy(disasterAlert.id.countDistinct().desc(), sigungu.asc())
                .fetch();
    }

    @Override
    public List<DisasterAlertStatResponse.DailyStat> getStatsByDate(AlertSearchRequest request) {
        NumberExpression<Integer> year  = disasterAlert.createdAt.year();
        NumberExpression<Integer> month = disasterAlert.createdAt.month();
        NumberExpression<Integer> day   = disasterAlert.createdAt.dayOfMonth();

        List<Tuple> rows = queryFactory
                .select(year, month, day, disasterAlert.id.countDistinct())
                .from(disasterAlert)
                .where(byAlertCondition(request))
                .groupBy(year, month, day)
                .orderBy(year.asc(), month.asc(), day.asc())
                .fetch();

        return rows.stream()
                .filter(t -> t.get(0, Integer.class) != null)
                .map(t -> new DisasterAlertStatResponse.DailyStat(
                        String.format("%04d-%02d-%02d",
                                t.get(0, Integer.class),
                                t.get(1, Integer.class),
                                t.get(2, Integer.class)),
                        t.get(3, Long.class)
                ))
                .collect(Collectors.toList());
    }

    @Override
    public List<DisasterAlertStatResponse.HourlyStat> getStatsByHour(AlertSearchRequest request) {
        // PostgreSQL: date_part('dow', ...) returns 0=Sun, 1=Mon, ..., 6=Sat
        NumberExpression<Integer> dow  = Expressions.numberTemplate(Integer.class, "function('date_part', 'dow', {0})", disasterAlert.createdAt);
        NumberExpression<Integer> hour = Expressions.numberTemplate(Integer.class, "function('date_part', 'hour', {0})", disasterAlert.createdAt);
        List<Tuple> rows = queryFactory
                .select(dow, hour, disasterAlert.id.countDistinct())
                .from(disasterAlert)
                .where(byAlertCondition(request))
                .groupBy(dow, hour)
                .orderBy(dow.asc(), hour.asc())
                .fetch();
        return rows.stream()
                .filter(t -> t.get(0, Integer.class) != null)
                .map(t -> new DisasterAlertStatResponse.HourlyStat(
                        t.get(0, Integer.class),
                        t.get(1, Integer.class),
                        t.get(2, Long.class)
                ))
                .collect(Collectors.toList());
    }

    @Override
    public List<DisasterAlertStatResponse.MonthlyTypeStat> getStatsByMonthType(AlertSearchRequest request) {
        NumberExpression<Integer> year  = disasterAlert.createdAt.year();
        NumberExpression<Integer> month = disasterAlert.createdAt.month();
        List<Tuple> rows = queryFactory
                .select(year, month, disasterAlert.disasterType, disasterAlert.id.countDistinct())
                .from(disasterAlert)
                .where(byAlertCondition(request).and(disasterAlert.disasterType.isNotNull()))
                .groupBy(year, month, disasterAlert.disasterType)
                .orderBy(year.asc(), month.asc())
                .fetch();
        return rows.stream()
                .filter(t -> t.get(0, Integer.class) != null)
                .map(t -> new DisasterAlertStatResponse.MonthlyTypeStat(
                        String.format("%04d-%02d", t.get(0, Integer.class), t.get(1, Integer.class)),
                        t.get(2, String.class),
                        t.get(3, Long.class)
                ))
                .collect(Collectors.toList());
    }

    @Override
    public List<DisasterAlertStatResponse.MonthlyTypeStat> getStatsByDateType(AlertSearchRequest request) {
        NumberExpression<Integer> year  = disasterAlert.createdAt.year();
        NumberExpression<Integer> month = disasterAlert.createdAt.month();
        NumberExpression<Integer> day   = disasterAlert.createdAt.dayOfMonth();
        List<Tuple> rows = queryFactory
                .select(year, month, day, disasterAlert.disasterType, disasterAlert.id.countDistinct())
                .from(disasterAlert)
                .where(byAlertCondition(request).and(disasterAlert.disasterType.isNotNull()))
                .groupBy(year, month, day, disasterAlert.disasterType)
                .orderBy(year.asc(), month.asc(), day.asc())
                .fetch();
        return rows.stream()
                .filter(t -> t.get(0, Integer.class) != null)
                .map(t -> new DisasterAlertStatResponse.MonthlyTypeStat(
                        String.format("%04d-%02d-%02d",
                                t.get(0, Integer.class), t.get(1, Integer.class), t.get(2, Integer.class)),
                        t.get(3, String.class),
                        t.get(4, Long.class)
                ))
                .collect(Collectors.toList());
    }

    /**
     * 법정동 코드 1-2번째 자리(시도)로 GROUP BY 하기 위한 표현식.
     * legalDistrict.name 을 regexp_replace/split_part 로 파싱하는 것보다 훨씬 저렴함
     * (인덱스는 못 타지만 정렬/비교 비용 자체가 거의 없음 — 실측 4.5s → 0.17s).
     */
    private StringTemplate sidoCodeExpr() {
        return Expressions.stringTemplate("function('left', {0}, 2)", legalDistrict.code);
    }

    /**
     * legal_district 테이블 전체(약 5만건, 저렴함)를 한 번만 읽어 시도 코드(2자리) → 표시명 맵을 만든다.
     * 세종특별자치시처럼 시군구 구분이 없어 "코드 뒤 N자리가 0"인 관례를 따르지 않는 코드가 있어
     * "전체" 코드가 아니라 legal_district.name 파싱 결과로 매핑해야 기존 동작과 100% 동일하다.
     *
     * 시군구 레벨(getWeatherBySigungu 등)은 코드 prefix로 그룹핑하지 않는다 — 수원시/성남시처럼
     * 구가 있는 일반시는 legal_district.code상 구별로 다른 코드를 쓰지만 기존 로직은 이름 파싱으로
     * "시 단위"까지만 묶으므로, code prefix로 바꾸면 구가 별도 그룹으로 쪼개져 회귀가 생긴다.
     */
    private Map<String, String> sidoNameByCode() {
        Map<String, String> result = new HashMap<>();
        queryFactory.select(legalDistrict.code, legalDistrict.name).from(legalDistrict).fetch()
                .forEach(t -> result.putIfAbsent(t.get(legalDistrict.code).substring(0, 2), sidoOf(t.get(legalDistrict.name))));
        return result;
    }

    private String sidoOf(String name) {
        return name.trim().replaceAll("\\s+", " ").split(" ")[0];
    }

    /**
     * 검색 조건을 만든다. 지역 이름 조건도 여기서 새로 만든다.
     *
     * <p>condition : {@link AlertSearchRequest}(region, districtCode, startDate, endDate, type, level, keyword)
     *
     * <p>condition -> 문자 검색 조건
     */
    private BooleanBuilder byAlertCondition(AlertSearchRequest condition) {
        return byAlertCondition(condition, regionNameOf(condition));
    }

    /**
     * 이미 만든 지역 이름 조건으로 검색 조건을 만든다.
     *
     * <p>condition : {@link AlertSearchRequest}(region, districtCode, startDate, endDate, type, level, keyword)
     * <p>regionName : 지역 이름 조건, 없으면 null ("경기도 파주시")
     *
     * <p>(condition, regionName) -> 문자 검색 조건 (값이 있는 것만 AND)
     */
    private BooleanBuilder byAlertCondition(AlertSearchRequest condition, BooleanExpression regionName) {
        BooleanBuilder b = new BooleanBuilder();
        // 문자 조건 : 값이 있는 항목만 더한다 (type="화재")
        if (condition.getStartDate() != null) b.and(dateGoe(condition.getStartDate()));
        if (condition.getEndDate() != null) b.and(dateLoe(condition.getEndDate()));
        if (condition.getType() != null) b.and(typeEq(condition.getType()));
        if (condition.getLevel() != null) b.and(levelEq(condition.getLevel()));
        if (condition.getKeyword() != null) b.and(keywordContains(condition.getKeyword()));

        // 지역 조건 : 문자에 달린 지역 중 하나라도 맞으면 통과 (EXISTS)
        if (regionName != null) b.and(regionExists(regionName));
        if (StringUtils.hasText(condition.getDistrictCode())) b.and(districtCodeExists(condition.getDistrictCode()));
        return b;
    }

    /**
     * 조인한 법정동에 거는 지역 조건을 만든다.
     *
     * <p>c : {@link AlertSearchRequest}(districtCode, region)
     *
     * <p>c -> 법정동 조건, 지역 검색이 없으면 null
     */
    private BooleanExpression regionFilterOnJoin(AlertSearchRequest c) {
        return StringUtils.hasText(c.getDistrictCode()) ? legalDistrict.code.eq(c.getDistrictCode()) : regionNameOf(c);
    }

    /**
     * 이미 만든 지역 이름 조건으로 조인한 법정동에 거는 조건을 고른다.
     *
     * <p>request : {@link AlertSearchRequest}(districtCode)
     * <p>regionName : 지역 이름 조건, 없으면 null ("경기도 파주시")
     *
     * <p>(request, regionName) -> districtCode 가 있으면 코드 일치 조건, 없으면 regionName
     */
    private BooleanExpression regionFilterOnJoin(AlertSearchRequest request, BooleanExpression regionName) {
        return StringUtils.hasText(request.getDistrictCode()) ? legalDistrict.code.eq(request.getDistrictCode()) : regionName;
    }

    /**
     * 요청의 지역 이름 조건을 만든다. 만들 때마다 DB 를 한 번 조회한다.
     *
     * <p>c : {@link AlertSearchRequest}(region)
     *
     * <p>c -> {@link #regionNameMatches} 조건
     * <p>예 : region=경기도 파주시 -> 파주시와 그 안의 지역 조건 / region 없음 -> null
     */
    private BooleanExpression regionNameOf(AlertSearchRequest c) {
        return StringUtils.hasText(c.getRegion()) ? regionNameMatches(c.getRegion()) : null;
    }

    /**
     * 지역 이름으로 문자를 거르는 조건을 만든다. 목록·통계·지도가 같이 써서 건수가 서로 같다.
     *
     * <p>region : 검색한 지역 이름 ("경기도 파주시 군내면")
     *
     * <p>region -> 법정동 검색 조건
     * <p>1. 확인 : 법정동 표에 같은 명칭이 있는지 조회
     * <p>2. 명칭의 일부 : "당산동" -> 당산동, 당산동1가
     * <p>3. 공식 명칭 : "경기도 파주시 군내면" -> 군내면, 군내면 백연리, 파주시 전체
     */
    private BooleanExpression regionNameMatches(String region) {
        // isOfficialName : 법정동 표에 똑같은 명칭이 있는지 (DB 조회 1번)
        boolean isOfficialName = queryFactory.selectOne().from(legalDistrict)
                .where(legalDistrict.nameCollateC.eq(region)) // name 에는 인덱스가 없다
                .fetchFirst() != null;
        // 명칭의 일부 : 그 글자가 들어간 지역 (LIKE %당산동%)
        if (!isOfficialName) {
            return legalDistrict.name.contains(region);
        }
        // 공식 명칭 : 자기 + 하위 + 감싸는 시군구 전체
        return legalDistrict.name.eq(region)
                .or(legalDistrict.name.startsWith(region + " ")) // 빈칸이 없으면 당산동이 당산동1가까지 찾는다
                .or(legalDistrict.name.in(RegionAlertCounts.containingNames(region)).and(isWholeSigungu()));
    }

    /**
     * 법정동이 시군구 전체를 가리키는지 거르는 조건을 만든다. {@link Region#isWholeSigungu()} 와 같은 규칙.
     *
     * <p>없음 -> 법정동 조건
     * <p>예 : 4111000000(수원시) -> 참, 4100000000(경기도) -> 거짓
     */
    private BooleanExpression isWholeSigungu() {
        return legalDistrict.code.endsWith("00000").and(legalDistrict.code.substring(2, 5).ne("000"));
    }

    /**
     * 문자에 달린 지역 중 조건에 맞는 것이 있는지 보는 조건을 만든다.
     *
     * <p>regionName : 지역 이름 조건 ("경기도 파주시")
     *
     * <p>regionName -> EXISTS 조건
     */
    private BooleanExpression regionExists(BooleanExpression regionName) {
        QDisasterAlertRegion dar = QDisasterAlertRegion.disasterAlertRegion;
        QLegalDistrict ld = QLegalDistrict.legalDistrict;
        return JPAExpressions
                .selectOne()
                .from(dar)
                .join(dar.legalDistrict, ld)
                .where(dar.disasterAlert.eq(disasterAlert)
                        .and(regionName))
                .exists();
    }

    private BooleanExpression districtCodeExists(String code) {
        QDisasterAlertRegion dar = QDisasterAlertRegion.disasterAlertRegion;
        QLegalDistrict ld = QLegalDistrict.legalDistrict;
        return JPAExpressions
                .selectOne()
                .from(dar)
                .join(dar.legalDistrict, ld)
                .where(dar.disasterAlert.eq(disasterAlert)
                        .and(ld.code.eq(code)))
                .exists();
    }

    private BooleanExpression dateGoe(LocalDate startDate) {
        return startDate != null ? disasterAlert.createdAt.goe(startDate.atStartOfDay()) : null;
    }

    private BooleanExpression dateLoe(LocalDate endDate) {
        return endDate != null ? disasterAlert.createdAt.loe(endDate.atTime(23, 59, 59, 999)) : null;
    }

    private BooleanExpression typeEq(String type) {
        return StringUtils.hasText(type) ? disasterAlert.disasterType.eq(type) : null;
    }

    private BooleanExpression levelEq(DisasterLevel level) {
        return level != null ? disasterAlert.emergencyLevel.eq(level) : null;
    }

    private BooleanExpression keywordContains(String keyword) {
        return StringUtils.hasText(keyword) ? disasterAlert.message.contains(keyword) : null;
    }

    // ===== USER ALERTS =====
    private Page<com.disaster.alert.alertapi.domain.useralert.model.UserDisasterAlert> searchUserAlerts(AlertSearchRequest cond, Pageable pageable) {
        QUserDisasterAlert ua = QUserDisasterAlert.userDisasterAlert;
        QUserDisasterAlertRegion uar = QUserDisasterAlertRegion.userDisasterAlertRegion;

        List<Long> ids = queryFactory
                .select(ua.id)
                .from(ua)
                .where(byUserAlertCondition(cond))
                .orderBy(ua.createdAt.desc())
                .offset(pageable.getOffset())
                .limit(pageable.getPageSize())
                .fetch();

        if (ids.isEmpty()) {
            return new PageImpl<>(List.of(), pageable, 0);
        }

        List<com.disaster.alert.alertapi.domain.useralert.model.UserDisasterAlert> contents = queryFactory
                .selectFrom(ua)
                .leftJoin(ua.regions, uar).fetchJoin()
                .leftJoin(uar.legalDistrict, legalDistrict).fetchJoin()
                .where(ua.id.in(ids))
                .distinct()
                .fetch();

        Map<Long, com.disaster.alert.alertapi.domain.useralert.model.UserDisasterAlert> byId = contents.stream()
                .collect(Collectors.toMap(com.disaster.alert.alertapi.domain.useralert.model.UserDisasterAlert::getId, it -> it));
        List<com.disaster.alert.alertapi.domain.useralert.model.UserDisasterAlert> ordered = ids.stream()
                .map(byId::get)
                .filter(Objects::nonNull)
                .collect(Collectors.toList());

        long total = countUserAlertsDistinct(cond);
        return new PageImpl<>(ordered, pageable, total);
    }

    private long countUserAlertsDistinct(AlertSearchRequest c) {
        QUserDisasterAlert ua = QUserDisasterAlert.userDisasterAlert;
        QUserDisasterAlertRegion uar = QUserDisasterAlertRegion.userDisasterAlertRegion;
        return queryFactory
                .select(ua.id.countDistinct())
                .from(ua)
                .join(ua.regions, uar)
                .join(uar.legalDistrict, legalDistrict)
                .where(byUserAlertCondition(c))
                .fetchOne();
    }

    private BooleanBuilder byUserAlertCondition(AlertSearchRequest condition) {
        QUserDisasterAlert ua = QUserDisasterAlert.userDisasterAlert;
        BooleanBuilder b = new BooleanBuilder();
        // 소프트 삭제 제외
        b.and(ua.isDeleted.isFalse());
        if (condition.getStartDate() != null) b.and(ua.createdAt.goe(condition.getStartDate().atStartOfDay()));
        if (condition.getEndDate() != null) b.and(ua.createdAt.loe(condition.getEndDate().atTime(23, 59, 59, 999)));
        if (condition.getType() != null) b.and(StringUtils.hasText(condition.getType()) ? ua.disasterType.eq(condition.getType()) : null);
        if (condition.getLevel() != null) b.and(ua.disasterLevel.eq(condition.getLevel()));
        if (condition.getKeyword() != null) b.and(StringUtils.hasText(condition.getKeyword()) ? ua.message.contains(condition.getKeyword()) : null);

        if (StringUtils.hasText(condition.getRegion())) b.and(userRegionExists(condition.getRegion()));
        if (StringUtils.hasText(condition.getDistrictCode())) b.and(userDistrictCodeExists(condition.getDistrictCode()));

        return b;
    }

    private BooleanExpression userRegionExists(String region) {
        QUserDisasterAlert ua = QUserDisasterAlert.userDisasterAlert;
        QUserDisasterAlertRegion uar = QUserDisasterAlertRegion.userDisasterAlertRegion;
        return JPAExpressions
                .selectOne()
                .from(uar)
                .join(uar.legalDistrict, legalDistrict)
                .where(uar.userDisasterAlert.eq(ua)
                        .and(legalDistrict.name.contains(region)))
                .exists();
    }

    private BooleanExpression userDistrictCodeExists(String code) {
        QUserDisasterAlert ua = QUserDisasterAlert.userDisasterAlert;
        QUserDisasterAlertRegion uar = QUserDisasterAlertRegion.userDisasterAlertRegion;
        return JPAExpressions
                .selectOne()
                .from(uar)
                .join(uar.legalDistrict, legalDistrict)
                .where(uar.userDisasterAlert.eq(ua)
                        .and(legalDistrict.code.eq(code)))
                .exists();
    }

    @Override
    public Page<CombinedAlertResponse> searchCombined(AlertSearchRequest req, String source, Pageable pageable) {
        boolean includeOfficial = source == null || source.equalsIgnoreCase("ALL") || source.equalsIgnoreCase("OFFICIAL");
        boolean includeUser = source == null || source.equalsIgnoreCase("ALL") || source.equalsIgnoreCase("USER");

        // 단일 소스만 포함되는 경우에는 해당 소스의 페이지네이션을 그대로 이용한다
        if (includeOfficial && !includeUser) {
            Page<DisasterAlert> page = this.searchAlerts(req, pageable);
            List<CombinedAlertResponse> mapped = page.getContent().stream()
                    .map(DisasterAlertResponseDto::from)
                    .map(CombinedAlertResponse::fromOfficial)
                    .toList();
            return new PageImpl<>(mapped, pageable, page.getTotalElements());
        }

        if (includeUser && !includeOfficial) {
            Page<UserDisasterAlert> page = this.searchUserAlerts(req, pageable);
            List<CombinedAlertResponse> mapped = page.getContent().stream()
                    .map(UserAlertDtos.Response::from)
                    .map(CombinedAlertResponse::fromUser)
                    .toList();
            return new PageImpl<>(mapped, pageable, page.getTotalElements());
        }

        List<CombinedAlertResponse> merged = new ArrayList<>();

        // ALL 케이스: 현재 페이지 윈도우를 정확히 계산하기 위해 offset+size 만큼을 각 소스에서 가져와 병합 후 슬라이싱
        int need = (int) Math.min(Integer.MAX_VALUE, pageable.getOffset() + pageable.getPageSize());
        int fetchSize = Math.max(need, pageable.getPageSize());

        if (includeOfficial) {
            Page<DisasterAlert> off = this.searchAlerts(req, PageRequest.of(0, fetchSize));
            merged.addAll(
                    off.getContent().stream()
                            .map(DisasterAlertResponseDto::from)
                            .map(CombinedAlertResponse::fromOfficial)
                            .toList()
            );
        }

        if (includeUser) {
            Page<UserDisasterAlert> ua = this.searchUserAlerts(req, PageRequest.of(0, fetchSize));
            merged.addAll(
                    ua.getContent().stream()
                            .map(UserAlertDtos.Response::from)
                            .map(CombinedAlertResponse::fromUser)
                            .toList()
            );
        }

        merged.sort((a, b) -> b.getCreatedAt().compareTo(a.getCreatedAt()));
        int start = Math.min((int) pageable.getOffset(), merged.size());
        int end = Math.min(start + pageable.getPageSize(), merged.size());
        List<CombinedAlertResponse> slice = merged.subList(start, end);

        // total은 각 소스의 total 합으로 계산해 정확한 totalPages 제공
        long total = 0L;
        if (includeOfficial) total += this.countAlertsDistinct(req);
        if (includeUser) total += this.countUserAlertsDistinct(req);
        return new PageImpl<>(slice, pageable, total);
    }

    @Override
    public List<WeatherCorrelationDto> getWeatherCorrelation(AlertSearchRequest request) {
        QWeatherDailySummary wds = QWeatherDailySummary.weatherDailySummary;

        NumberExpression<Integer> year  = disasterAlert.createdAt.year();
        NumberExpression<Integer> month = disasterAlert.createdAt.month();
        NumberExpression<Integer> day   = disasterAlert.createdAt.dayOfMonth();

        List<Tuple> rows = queryFactory
                .select(
                        year,
                        month,
                        day,
                        disasterAlert.id.countDistinct(),
                        wds.avgTemp.avg(),
                        wds.minTemp.min(),
                        wds.maxTemp.max(),
                        wds.totalPrecip.max(),
                        wds.avgWindSpeed.avg()
                )
                .from(disasterAlert)
                .join(disasterAlert.disasterAlertRegions, disasterAlertRegion)
                .join(disasterAlertRegion.legalDistrict, legalDistrict)
                .leftJoin(wds).on(
                        wds.legalDistrictCode.eq(legalDistrict.code)
                        .and(wds.date.eq(Expressions.dateTemplate(java.time.LocalDate.class, "cast({0} as date)", disasterAlert.createdAt)))
                )
                .where(byAlertCondition(request), regionFilterOnJoin(request))
                .groupBy(year, month, day)
                .orderBy(year.asc(), month.asc(), day.asc())
                .fetch();

        if (rows.isEmpty()) return List.of();

        // 날짜별 최다 재난 유형 (별도 쿼리)
        List<Tuple> typeRows = queryFactory
                .select(year, month, day, disasterAlert.disasterType, disasterAlert.id.countDistinct())
                .from(disasterAlert)
                .where(byAlertCondition(request), disasterAlert.disasterType.isNotNull())
                .groupBy(year, month, day, disasterAlert.disasterType)
                .orderBy(year.asc(), month.asc(), day.asc(), disasterAlert.id.countDistinct().desc())
                .fetch();

        Map<String, String> primaryTypeByDate = new LinkedHashMap<>();
        for (Tuple t : typeRows) {
            if (t.get(0, Integer.class) == null) continue;
            String key = String.format("%04d-%02d-%02d",
                    t.get(0, Integer.class), t.get(1, Integer.class), t.get(2, Integer.class));
            primaryTypeByDate.putIfAbsent(key, t.get(3, String.class));
        }

        return rows.stream()
                .filter(t -> t.get(0, Integer.class) != null)
                .map(t -> {
                    String dateKey = String.format("%04d-%02d-%02d",
                            t.get(0, Integer.class), t.get(1, Integer.class), t.get(2, Integer.class));
                    return new WeatherCorrelationDto(
                            dateKey,
                            t.get(3, Long.class),
                            t.get(4, Double.class),
                            t.get(5, Double.class),
                            t.get(6, Double.class),
                            t.get(7, Double.class),
                            t.get(8, Double.class),
                            primaryTypeByDate.get(dateKey)
                    );
                })
                .collect(Collectors.toList());
    }

    @Override
    public List<WeatherTypeStatDto> getWeatherByType(AlertSearchRequest request) {
        QWeatherDailySummary wds = QWeatherDailySummary.weatherDailySummary;
        NumberExpression<Integer> year  = disasterAlert.createdAt.year();
        NumberExpression<Integer> month = disasterAlert.createdAt.month();
        NumberExpression<Integer> day   = disasterAlert.createdAt.dayOfMonth();

        List<Tuple> rows = queryFactory
                .select(year, month, day,
                        disasterAlert.disasterType,
                        disasterAlert.id.countDistinct(),
                        wds.avgTemp.avg(),
                        wds.minTemp.min(),
                        wds.maxTemp.max(),
                        wds.totalPrecip.max())
                .from(disasterAlert)
                .join(disasterAlert.disasterAlertRegions, disasterAlertRegion)
                .join(disasterAlertRegion.legalDistrict, legalDistrict)
                .leftJoin(wds).on(
                        wds.legalDistrictCode.eq(legalDistrict.code)
                        .and(wds.date.eq(Expressions.dateTemplate(java.time.LocalDate.class, "cast({0} as date)", disasterAlert.createdAt))))
                .where(byAlertCondition(request), regionFilterOnJoin(request),
                        disasterAlert.disasterType.isNotNull())
                .groupBy(year, month, day, disasterAlert.disasterType)
                .orderBy(year.asc(), month.asc(), day.asc(), disasterAlert.id.countDistinct().desc())
                .fetch();

        return rows.stream()
                .filter(t -> t.get(0, Integer.class) != null)
                .map(t -> new WeatherTypeStatDto(
                        String.format("%04d-%02d-%02d",
                                t.get(0, Integer.class), t.get(1, Integer.class), t.get(2, Integer.class)),
                        t.get(3, String.class),
                        t.get(4, Long.class),
                        t.get(5, Double.class),
                        t.get(6, Double.class),
                        t.get(7, Double.class),
                        t.get(8, Double.class)))
                .collect(Collectors.toList());
    }

    @Override
    public List<WeatherRegionStatDto> getWeatherBySido(AlertSearchRequest request) {
        QWeatherDailySummary wds = QWeatherDailySummary.weatherDailySummary;
        NumberExpression<Integer> year  = disasterAlert.createdAt.year();
        NumberExpression<Integer> month = disasterAlert.createdAt.month();
        NumberExpression<Integer> day   = disasterAlert.createdAt.dayOfMonth();

        StringTemplate sido = sidoCodeExpr();

        List<Tuple> rows = queryFactory
                .select(year, month, day, sido,
                        disasterAlert.id.countDistinct(),
                        wds.avgTemp.avg(),
                        wds.minTemp.min(),
                        wds.maxTemp.max(),
                        wds.totalPrecip.max())
                .from(disasterAlert)
                .join(disasterAlert.disasterAlertRegions, disasterAlertRegion)
                .join(disasterAlertRegion.legalDistrict, legalDistrict)
                .leftJoin(wds).on(
                        wds.legalDistrictCode.eq(legalDistrict.code)
                        .and(wds.date.eq(Expressions.dateTemplate(java.time.LocalDate.class, "cast({0} as date)", disasterAlert.createdAt))))
                .where(byAlertCondition(request), regionFilterOnJoin(request))
                .groupBy(year, month, day, sido)
                .orderBy(year.asc(), month.asc(), day.asc())
                .fetch();

        Map<String, String> sidoNames = sidoNameByCode();
        return rows.stream()
                .filter(t -> t.get(0, Integer.class) != null)
                .map(t -> new WeatherRegionStatDto(
                        String.format("%04d-%02d-%02d",
                                t.get(0, Integer.class), t.get(1, Integer.class), t.get(2, Integer.class)),
                        sidoNames.getOrDefault(t.get(3, String.class), t.get(3, String.class)),
                        t.get(4, Long.class),
                        t.get(5, Double.class),
                        t.get(6, Double.class),
                        t.get(7, Double.class),
                        t.get(8, Double.class)))
                .collect(Collectors.toList());
    }

    // frontend/src/app/stats/charts/WeatherByRegionChart.tsx가 총 건수 기준 상위 10개
    // 지역만 차트에 그리고 나머지는 버린다 — 264개 후보 시군구×날짜 전체를 응답에 실어
    // 보내봐야 프론트가 90% 이상을 버리므로, 서버에서 미리 상위 10개로 좁혀서 응답
    // 크기 자체를 줄인다(응답 계약은 동일, 포함되는 지역 집합만 서버가 선(先) 결정).
    // 이 숫자를 바꾸면 프론트의 slice(0, 10)도 함께 맞춰야 한다 — 서버가 더 적게 주면
    // 프론트가 부족한 채로 그리고, 더 많이 줘도 프론트가 나머지를 조용히 버린다.
    private static final int WEATHER_REGION_TOP_N = 10;

    @Override
    public List<WeatherRegionStatDto> getWeatherBySigungu(AlertSearchRequest request) {
        QWeatherDailySummary wds = QWeatherDailySummary.weatherDailySummary;
        NumberExpression<Integer> year  = disasterAlert.createdAt.year();
        NumberExpression<Integer> month = disasterAlert.createdAt.month();
        NumberExpression<Integer> day   = disasterAlert.createdAt.dayOfMonth();

        StringExpression sigungu = sigunguExpr();

        List<String> topSigungu = queryFactory
                .select(sigungu)
                .from(disasterAlert)
                .join(disasterAlert.disasterAlertRegions, disasterAlertRegion)
                .join(disasterAlertRegion.legalDistrict, legalDistrict)
                .where(byAlertCondition(request), regionFilterOnJoin(request))
                .groupBy(sigungu)
                // count.desc()만 쓰면 동률(10위/11위 등)일 때 순서가 결정되지 않아 LIMIT
                // 결과가 실행마다(캐시 갱신 시) 달라질 수 있다 — getStatsSigungu/
                // getStatsSigunguBreakdown과 동일하게 이름 오름차순을 2차 키로 고정.
                .orderBy(disasterAlert.id.countDistinct().desc(), sigungu.asc())
                .limit(WEATHER_REGION_TOP_N)
                .fetch();

        if (topSigungu.isEmpty()) return List.of();

        List<Tuple> rows = queryFactory
                .select(year, month, day, sigungu,
                        disasterAlert.id.countDistinct(),
                        wds.avgTemp.avg(),
                        wds.minTemp.min(),
                        wds.maxTemp.max(),
                        wds.totalPrecip.max())
                .from(disasterAlert)
                .join(disasterAlert.disasterAlertRegions, disasterAlertRegion)
                .join(disasterAlertRegion.legalDistrict, legalDistrict)
                .leftJoin(wds).on(
                        wds.legalDistrictCode.eq(legalDistrict.code)
                        .and(wds.date.eq(Expressions.dateTemplate(java.time.LocalDate.class, "cast({0} as date)", disasterAlert.createdAt))))
                .where(byAlertCondition(request), regionFilterOnJoin(request), legalDistrict.sigunguName.in(topSigungu))
                .groupBy(year, month, day, sigungu)
                .orderBy(year.asc(), month.asc(), day.asc())
                .fetch();

        return rows.stream()
                .filter(t -> t.get(0, Integer.class) != null)
                .map(t -> new WeatherRegionStatDto(
                        String.format("%04d-%02d-%02d",
                                t.get(0, Integer.class), t.get(1, Integer.class), t.get(2, Integer.class)),
                        t.get(3, String.class),
                        t.get(4, Long.class),
                        t.get(5, Double.class),
                        t.get(6, Double.class),
                        t.get(7, Double.class),
                        t.get(8, Double.class)))
                .collect(Collectors.toList());
    }

    // ─── 시간별 날씨 상관 (weather_hourly_correlation_rollup, type/level/keyword 필터 없을 때) ──
    // type/level/keyword 필터가 있으면 롤업(alert_count가 유형 무관 전체 건수)으로 답할 수 없어
    // weather_observation 라이브 조인으로 폴백한다 (7일 이하 기간 전용 — 프론트에서만 강제).

    @Override
    public List<WeatherCorrelationDto> getWeatherHourlyCorrelation(AlertSearchRequest request) {
        return isUnfilteredForRollup(request)
                ? getWeatherHourlyCorrelationFromRollup(request)
                : getWeatherHourlyCorrelationLive(request);
    }

    private List<WeatherCorrelationDto> getWeatherHourlyCorrelationFromRollup(AlertSearchRequest request) {
        QWeatherHourlyCorrelationRollup r = QWeatherHourlyCorrelationRollup.weatherHourlyCorrelationRollup;

        // 주의: r.alertCount는 시군구별 값이라 그대로 SUM하면 여러 시군구에 걸친 alert가 중복
        // 집계된다 (countDistinct가 아님). 표시용 건수는 weather 조인 없는 별도 경량 쿼리로
        // 정확히 구하고, 롤업의 alertCount는 가중평균의 가중치로만 쓴다.
        List<Tuple> rows = queryFactory
                .select(r.bucketHour,
                        weightedAvg(r.avgTemp, r.alertCount),
                        weightedAvg(r.avgPrecip, r.alertCount),
                        weightedAvg(r.avgWindSpeed, r.alertCount))
                .from(r)
                .join(legalDistrict).on(legalDistrict.code.eq(r.legalDistrictCode))
                .where(rollupDateCondition(request, r.bucketHour), regionFilterOnJoin(request))
                .groupBy(r.bucketHour)
                .orderBy(r.bucketHour.asc())
                .fetch();

        if (rows.isEmpty()) return List.of();

        Map<String, String> primaryTypeByHour = primaryTypeByHour(request);
        Map<String, Long> alertCountByHour = alertCountByHour(request);

        return rows.stream()
                .map(t -> {
                    String key = hourKey(t.get(0, LocalDateTime.class));
                    return new WeatherCorrelationDto(
                            key,
                            alertCountByHour.getOrDefault(key, 0L),
                            t.get(1, Double.class),
                            null, null,           // minTemp/maxTemp — 시간별에는 없음
                            t.get(2, Double.class),
                            t.get(3, Double.class),
                            primaryTypeByHour.get(key)
                    );
                })
                .collect(Collectors.toList());
    }

    /** 시간당 정확한 alert 건수(countDistinct) — weather 조인 없이 disasterAlert만 대상이라 이미 충분히 빠르다. */
    private Map<String, Long> alertCountByHour(AlertSearchRequest request) {
        NumberExpression<Integer> year  = disasterAlert.createdAt.year();
        NumberExpression<Integer> month = disasterAlert.createdAt.month();
        NumberExpression<Integer> day   = disasterAlert.createdAt.dayOfMonth();
        NumberExpression<Integer> hour  = disasterAlert.createdAt.hour();

        List<Tuple> rows = queryFactory
                .select(year, month, day, hour, disasterAlert.id.countDistinct())
                .from(disasterAlert)
                .where(byAlertCondition(request))
                .groupBy(year, month, day, hour)
                .fetch();

        Map<String, Long> result = new HashMap<>();
        for (Tuple t : rows) {
            if (t.get(0, Integer.class) == null) continue;
            result.put(String.format("%04d-%02d-%02d %02d:00",
                            t.get(0, Integer.class), t.get(1, Integer.class),
                            t.get(2, Integer.class), t.get(3, Integer.class)),
                    t.get(4, Long.class));
        }
        return result;
    }

    private List<WeatherCorrelationDto> getWeatherHourlyCorrelationLive(AlertSearchRequest request) {
        QWeatherObservation wo = QWeatherObservation.weatherObservation;

        NumberExpression<Integer> year  = disasterAlert.createdAt.year();
        NumberExpression<Integer> month = disasterAlert.createdAt.month();
        NumberExpression<Integer> day   = disasterAlert.createdAt.dayOfMonth();
        NumberExpression<Integer> hour  = disasterAlert.createdAt.hour();

        List<Tuple> rows = queryFactory
                .select(year, month, day, hour,
                        disasterAlert.id.countDistinct(),
                        wo.temperature.avg(),
                        wo.precipitation.avg(),
                        wo.windSpeed.avg())
                .from(disasterAlert)
                .join(disasterAlert.disasterAlertRegions, disasterAlertRegion)
                .join(disasterAlertRegion.legalDistrict, legalDistrict)
                .leftJoin(wo).on(
                        wo.legalDistrictCode.eq(legalDistrict.code)
                        .and(wo.observedAt.year().eq(disasterAlert.createdAt.year()))
                        .and(wo.observedAt.month().eq(disasterAlert.createdAt.month()))
                        .and(wo.observedAt.dayOfMonth().eq(disasterAlert.createdAt.dayOfMonth()))
                        .and(wo.observedAt.hour().eq(disasterAlert.createdAt.hour())))
                .where(byAlertCondition(request), regionFilterOnJoin(request))
                .groupBy(year, month, day, hour)
                .orderBy(year.asc(), month.asc(), day.asc(), hour.asc())
                .fetch();

        if (rows.isEmpty()) return List.of();

        Map<String, String> primaryTypeByHour = primaryTypeByHour(request);

        return rows.stream()
                .filter(t -> t.get(0, Integer.class) != null)
                .map(t -> {
                    String key = String.format("%04d-%02d-%02d %02d:00",
                            t.get(0, Integer.class), t.get(1, Integer.class),
                            t.get(2, Integer.class), t.get(3, Integer.class));
                    return new WeatherCorrelationDto(
                            key,
                            t.get(4, Long.class),
                            t.get(5, Double.class),
                            null, null,           // minTemp/maxTemp — 시간별에는 없음
                            t.get(6, Double.class),
                            t.get(7, Double.class),
                            primaryTypeByHour.get(key)
                    );
                })
                .collect(Collectors.toList());
    }

    /** disasterType별 시간당 건수 상위 1건 — weather 조인과 무관하므로 롤업/라이브 양쪽에서 공용. */
    private Map<String, String> primaryTypeByHour(AlertSearchRequest request) {
        NumberExpression<Integer> year  = disasterAlert.createdAt.year();
        NumberExpression<Integer> month = disasterAlert.createdAt.month();
        NumberExpression<Integer> day   = disasterAlert.createdAt.dayOfMonth();
        NumberExpression<Integer> hour  = disasterAlert.createdAt.hour();

        List<Tuple> typeRows = queryFactory
                .select(year, month, day, hour, disasterAlert.disasterType, disasterAlert.id.countDistinct())
                .from(disasterAlert)
                .where(byAlertCondition(request), disasterAlert.disasterType.isNotNull())
                .groupBy(year, month, day, hour, disasterAlert.disasterType)
                .orderBy(year.asc(), month.asc(), day.asc(), hour.asc(), disasterAlert.id.countDistinct().desc())
                .fetch();

        Map<String, String> result = new LinkedHashMap<>();
        for (Tuple t : typeRows) {
            if (t.get(0, Integer.class) == null) continue;
            String key = String.format("%04d-%02d-%02d %02d:00",
                    t.get(0, Integer.class), t.get(1, Integer.class),
                    t.get(2, Integer.class), t.get(3, Integer.class));
            result.putIfAbsent(key, t.get(4, String.class));
        }
        return result;
    }

    /** type/level/keyword 필터가 없어야 롤업(alert_count가 유형 무관 전체 건수)으로 답할 수 있다. */
    private boolean isUnfilteredForRollup(AlertSearchRequest request) {
        return request.getType() == null && request.getLevel() == null && !StringUtils.hasText(request.getKeyword());
    }

    private BooleanBuilder rollupDateCondition(AlertSearchRequest request, DateTimePath<LocalDateTime> bucketHour) {
        BooleanBuilder b = new BooleanBuilder();
        if (request.getStartDate() != null) b.and(bucketHour.goe(request.getStartDate().atStartOfDay()));
        if (request.getEndDate() != null) b.and(bucketHour.loe(request.getEndDate().atTime(23, 59, 59, 999)));
        return b;
    }

    /** alert_count로 가중한 평균 — NULL(날씨 미수집) 행은 분자/분모 양쪽에서 제외. */
    private NumberExpression<Double> weightedAvg(NumberPath<Double> valueCol, NumberPath<Integer> weightCol) {
        return Expressions.numberTemplate(Double.class,
                "SUM(CASE WHEN {0} IS NOT NULL THEN {0} * {1} ELSE 0 END) / NULLIF(SUM(CASE WHEN {0} IS NOT NULL THEN {1} ELSE 0 END), 0)",
                valueCol, weightCol);
    }

    private String hourKey(LocalDateTime dt) {
        return String.format("%04d-%02d-%02d %02d:00", dt.getYear(), dt.getMonthValue(), dt.getDayOfMonth(), dt.getHour());
    }

    @Override
    public List<WeatherTypeStatDto> getWeatherHourlyByType(AlertSearchRequest request) {
        QWeatherObservation wo = QWeatherObservation.weatherObservation;

        NumberExpression<Integer> year  = disasterAlert.createdAt.year();
        NumberExpression<Integer> month = disasterAlert.createdAt.month();
        NumberExpression<Integer> day   = disasterAlert.createdAt.dayOfMonth();
        NumberExpression<Integer> hour  = disasterAlert.createdAt.hour();
        // weather_observation은 1시간 단위로만 적재되므로(observed_at이 항상 정각) createdAt을
        // 정각으로 truncate한 값과 단일 동등비교로 조인할 수 있다. 예전엔 year/month/day/hour를
        // 4개 함수로 각각 뽑아 비교했는데, 양쪽 다 함수로 감싼 비교라 인덱스를 못 타고
        // disasterType까지 GROUP BY에 추가되면서 다른 시간별 날씨 API(1~1.4초)보다도 훨씬 느려져
        // (약 5.8초) 응답이 왔다. date_trunc 단일 비교로 바꾸면 observed_at 인덱스를 탈 수 있다.
        DateTimeTemplate<LocalDateTime> createdAtHour = Expressions.dateTimeTemplate(
                LocalDateTime.class, "date_trunc('hour', {0})", disasterAlert.createdAt);

        List<Tuple> rows = queryFactory
                .select(year, month, day, hour,
                        disasterAlert.disasterType,
                        disasterAlert.id.countDistinct(),
                        wo.temperature.avg(),
                        wo.precipitation.avg())
                .from(disasterAlert)
                .join(disasterAlert.disasterAlertRegions, disasterAlertRegion)
                .join(disasterAlertRegion.legalDistrict, legalDistrict)
                .leftJoin(wo).on(
                        wo.legalDistrictCode.eq(legalDistrict.code)
                        .and(wo.observedAt.eq(createdAtHour)))
                .where(byAlertCondition(request), regionFilterOnJoin(request),
                        disasterAlert.disasterType.isNotNull())
                .groupBy(year, month, day, hour, disasterAlert.disasterType)
                .orderBy(year.asc(), month.asc(), day.asc(), hour.asc(), disasterAlert.id.countDistinct().desc())
                .fetch();

        return rows.stream()
                .filter(t -> t.get(0, Integer.class) != null)
                .map(t -> new WeatherTypeStatDto(
                        String.format("%04d-%02d-%02d %02d:00",
                                t.get(0, Integer.class), t.get(1, Integer.class),
                                t.get(2, Integer.class), t.get(3, Integer.class)),
                        t.get(4, String.class),
                        t.get(5, Long.class),
                        t.get(6, Double.class),
                        null, null,
                        t.get(7, Double.class)))
                .collect(Collectors.toList());
    }

    @Override
    public List<WeatherRegionStatDto> getWeatherHourlyBySido(AlertSearchRequest request) {
        return isUnfilteredForRollup(request)
                ? getWeatherHourlyBySidoFromRollup(request)
                : getWeatherHourlyBySidoLive(request);
    }

    private List<WeatherRegionStatDto> getWeatherHourlyBySidoFromRollup(AlertSearchRequest request) {
        QWeatherHourlyCorrelationRollup r = QWeatherHourlyCorrelationRollup.weatherHourlyCorrelationRollup;
        StringTemplate sido = Expressions.stringTemplate("function('left', {0}, 2)", r.legalDistrictCode);

        // 표시용 건수는 weather 조인 없는 alertCountByHourAndSido로 정확히 구한다 (사유는
        // getWeatherHourlyCorrelationFromRollup 주석 참고 — 같은 시도 내 여러 시군구에 걸친
        // alert가 r.alertCount 단순 SUM으로는 중복 집계됨).
        List<Tuple> rows = queryFactory
                .select(r.bucketHour, sido,
                        weightedAvg(r.avgTemp, r.alertCount),
                        weightedAvg(r.avgPrecip, r.alertCount))
                .from(r)
                .join(legalDistrict).on(legalDistrict.code.eq(r.legalDistrictCode))
                .where(rollupDateCondition(request, r.bucketHour), regionFilterOnJoin(request))
                .groupBy(r.bucketHour, sido)
                .orderBy(r.bucketHour.asc())
                .fetch();

        Map<String, String> sidoNames = sidoNameByCode();
        Map<String, Long> alertCountByHourAndSido = alertCountByHourAndSido(request);
        return rows.stream()
                .map(t -> {
                    String sidoCode = t.get(1, String.class);
                    String key = hourKey(t.get(0, LocalDateTime.class)) + "|" + sidoCode;
                    return new WeatherRegionStatDto(
                            hourKey(t.get(0, LocalDateTime.class)),
                            sidoNames.getOrDefault(sidoCode, sidoCode),
                            alertCountByHourAndSido.getOrDefault(key, 0L),
                            t.get(2, Double.class),
                            null, null,
                            t.get(3, Double.class));
                })
                .collect(Collectors.toList());
    }

    /** 시간×시도별 정확한 alert 건수 — weather 조인 없이 disasterAlertRegion/legalDistrict만 대상이라 빠르다. */
    private Map<String, Long> alertCountByHourAndSido(AlertSearchRequest request) {
        NumberExpression<Integer> year  = disasterAlert.createdAt.year();
        NumberExpression<Integer> month = disasterAlert.createdAt.month();
        NumberExpression<Integer> day   = disasterAlert.createdAt.dayOfMonth();
        NumberExpression<Integer> hour  = disasterAlert.createdAt.hour();
        StringTemplate sido = sidoCodeExpr();

        List<Tuple> rows = queryFactory
                .select(year, month, day, hour, sido, disasterAlert.id.countDistinct())
                .from(disasterAlert)
                .join(disasterAlert.disasterAlertRegions, disasterAlertRegion)
                .join(disasterAlertRegion.legalDistrict, legalDistrict)
                .where(byAlertCondition(request), regionFilterOnJoin(request))
                .groupBy(year, month, day, hour, sido)
                .fetch();

        Map<String, Long> result = new HashMap<>();
        for (Tuple t : rows) {
            if (t.get(0, Integer.class) == null) continue;
            String key = String.format("%04d-%02d-%02d %02d:00",
                            t.get(0, Integer.class), t.get(1, Integer.class),
                            t.get(2, Integer.class), t.get(3, Integer.class))
                    + "|" + t.get(4, String.class);
            result.put(key, t.get(5, Long.class));
        }
        return result;
    }

    private List<WeatherRegionStatDto> getWeatherHourlyBySidoLive(AlertSearchRequest request) {
        QWeatherObservation wo = QWeatherObservation.weatherObservation;

        NumberExpression<Integer> year  = disasterAlert.createdAt.year();
        NumberExpression<Integer> month = disasterAlert.createdAt.month();
        NumberExpression<Integer> day   = disasterAlert.createdAt.dayOfMonth();
        NumberExpression<Integer> hour  = disasterAlert.createdAt.hour();

        StringTemplate sido = sidoCodeExpr();

        List<Tuple> rows = queryFactory
                .select(year, month, day, hour, sido,
                        disasterAlert.id.countDistinct(),
                        wo.temperature.avg(),
                        wo.precipitation.avg())
                .from(disasterAlert)
                .join(disasterAlert.disasterAlertRegions, disasterAlertRegion)
                .join(disasterAlertRegion.legalDistrict, legalDistrict)
                .leftJoin(wo).on(
                        wo.legalDistrictCode.eq(legalDistrict.code)
                        .and(wo.observedAt.year().eq(disasterAlert.createdAt.year()))
                        .and(wo.observedAt.month().eq(disasterAlert.createdAt.month()))
                        .and(wo.observedAt.dayOfMonth().eq(disasterAlert.createdAt.dayOfMonth()))
                        .and(wo.observedAt.hour().eq(disasterAlert.createdAt.hour())))
                .where(byAlertCondition(request), regionFilterOnJoin(request))
                .groupBy(year, month, day, hour, sido)
                .orderBy(year.asc(), month.asc(), day.asc(), hour.asc())
                .fetch();

        Map<String, String> sidoNames = sidoNameByCode();
        return rows.stream()
                .filter(t -> t.get(0, Integer.class) != null)
                .map(t -> new WeatherRegionStatDto(
                        String.format("%04d-%02d-%02d %02d:00",
                                t.get(0, Integer.class), t.get(1, Integer.class),
                                t.get(2, Integer.class), t.get(3, Integer.class)),
                        sidoNames.getOrDefault(t.get(4, String.class), t.get(4, String.class)),
                        t.get(5, Long.class),
                        t.get(6, Double.class),
                        null, null,
                        t.get(7, Double.class)))
                .collect(Collectors.toList());
    }

    @Override
    public List<WeatherRegionStatDto> getWeatherHourlyBySigungu(AlertSearchRequest request) {
        return isUnfilteredForRollup(request)
                ? getWeatherHourlyBySigunguFromRollup(request)
                : getWeatherHourlyBySigunguLive(request);
    }

    private List<WeatherRegionStatDto> getWeatherHourlyBySigunguFromRollup(AlertSearchRequest request) {
        QWeatherHourlyCorrelationRollup r = QWeatherHourlyCorrelationRollup.weatherHourlyCorrelationRollup;
        StringExpression sigungu = sigunguExpr();

        // 표시용 건수는 weather 조인 없는 alertCountByHourAndSigungu로 정확히 구한다 (사유는
        // getWeatherHourlyCorrelationFromRollup 주석 참고 — 수원시/성남시처럼 구가 나뉜 일반시는
        // legal_district_code가 구별로 달라 같은 시군구 표시명 안에서도 r.alertCount 단순 SUM이
        // 중복 집계될 수 있음).
        List<Tuple> rows = queryFactory
                .select(r.bucketHour, sigungu,
                        weightedAvg(r.avgTemp, r.alertCount),
                        weightedAvg(r.avgPrecip, r.alertCount))
                .from(r)
                .join(legalDistrict).on(legalDistrict.code.eq(r.legalDistrictCode))
                .where(rollupDateCondition(request, r.bucketHour), regionFilterOnJoin(request))
                .groupBy(r.bucketHour, sigungu)
                .orderBy(r.bucketHour.asc())
                .fetch();

        Map<String, Long> alertCountByHourAndSigungu = alertCountByHourAndSigungu(request);
        return rows.stream()
                .map(t -> {
                    String sigunguName = t.get(1, String.class);
                    String key = hourKey(t.get(0, LocalDateTime.class)) + "|" + sigunguName;
                    return new WeatherRegionStatDto(
                            hourKey(t.get(0, LocalDateTime.class)),
                            sigunguName,
                            alertCountByHourAndSigungu.getOrDefault(key, 0L),
                            t.get(2, Double.class),
                            null, null,
                            t.get(3, Double.class));
                })
                .collect(Collectors.toList());
    }

    /** 시간×시군구별 정확한 alert 건수 — weather 조인 없이 disasterAlertRegion/legalDistrict만 대상이라 빠르다. */
    private Map<String, Long> alertCountByHourAndSigungu(AlertSearchRequest request) {
        NumberExpression<Integer> year  = disasterAlert.createdAt.year();
        NumberExpression<Integer> month = disasterAlert.createdAt.month();
        NumberExpression<Integer> day   = disasterAlert.createdAt.dayOfMonth();
        NumberExpression<Integer> hour  = disasterAlert.createdAt.hour();
        StringExpression sigungu = sigunguExpr();

        List<Tuple> rows = queryFactory
                .select(year, month, day, hour, sigungu, disasterAlert.id.countDistinct())
                .from(disasterAlert)
                .join(disasterAlert.disasterAlertRegions, disasterAlertRegion)
                .join(disasterAlertRegion.legalDistrict, legalDistrict)
                .where(byAlertCondition(request), regionFilterOnJoin(request))
                .groupBy(year, month, day, hour, sigungu)
                .fetch();

        Map<String, Long> result = new HashMap<>();
        for (Tuple t : rows) {
            if (t.get(0, Integer.class) == null) continue;
            String key = String.format("%04d-%02d-%02d %02d:00",
                            t.get(0, Integer.class), t.get(1, Integer.class),
                            t.get(2, Integer.class), t.get(3, Integer.class))
                    + "|" + t.get(4, String.class);
            result.put(key, t.get(5, Long.class));
        }
        return result;
    }

    private List<WeatherRegionStatDto> getWeatherHourlyBySigunguLive(AlertSearchRequest request) {
        QWeatherObservation wo = QWeatherObservation.weatherObservation;

        NumberExpression<Integer> year  = disasterAlert.createdAt.year();
        NumberExpression<Integer> month = disasterAlert.createdAt.month();
        NumberExpression<Integer> day   = disasterAlert.createdAt.dayOfMonth();
        NumberExpression<Integer> hour  = disasterAlert.createdAt.hour();

        StringExpression sigungu = sigunguExpr();

        List<Tuple> rows = queryFactory
                .select(year, month, day, hour, sigungu,
                        disasterAlert.id.countDistinct(),
                        wo.temperature.avg(),
                        wo.precipitation.avg())
                .from(disasterAlert)
                .join(disasterAlert.disasterAlertRegions, disasterAlertRegion)
                .join(disasterAlertRegion.legalDistrict, legalDistrict)
                .leftJoin(wo).on(
                        wo.legalDistrictCode.eq(legalDistrict.code)
                        .and(wo.observedAt.year().eq(disasterAlert.createdAt.year()))
                        .and(wo.observedAt.month().eq(disasterAlert.createdAt.month()))
                        .and(wo.observedAt.dayOfMonth().eq(disasterAlert.createdAt.dayOfMonth()))
                        .and(wo.observedAt.hour().eq(disasterAlert.createdAt.hour())))
                .where(byAlertCondition(request), regionFilterOnJoin(request))
                .groupBy(year, month, day, hour, sigungu)
                .orderBy(year.asc(), month.asc(), day.asc(), hour.asc())
                .fetch();

        return rows.stream()
                .filter(t -> t.get(0, Integer.class) != null)
                .map(t -> new WeatherRegionStatDto(
                        String.format("%04d-%02d-%02d %02d:00",
                                t.get(0, Integer.class), t.get(1, Integer.class),
                                t.get(2, Integer.class), t.get(3, Integer.class)),
                        t.get(4, String.class),
                        t.get(5, Long.class),
                        t.get(6, Double.class),
                        null, null,
                        t.get(7, Double.class)))
                .collect(Collectors.toList());
    }

    /**
     * legalDistrict.name의 첫 두 토큰("시/도 + 시/군/구")을 시군구 표시명으로 파싱한 값.
     * V117부터 legal_district.sigungu_name(GENERATED STORED)을 그대로 반환한다 — 조회 시점마다
     * regexp_replace/split_part를 다시 계산하지 않는다.
     */
    private StringExpression sigunguExpr() {
        return legalDistrict.sigunguName;
    }

    @Override
    public Optional<AlertWeatherDto> getAlertWeather(Long alertId) {
        QWeatherDailySummary wds = QWeatherDailySummary.weatherDailySummary;

        Tuple result = queryFactory
                .select(wds.avgTemp.avg(), wds.totalPrecip.avg(), wds.avgWindSpeed.avg())
                .from(disasterAlert)
                .join(disasterAlert.disasterAlertRegions, disasterAlertRegion)
                .join(disasterAlertRegion.legalDistrict, legalDistrict)
                .leftJoin(wds).on(
                        wds.legalDistrictCode.eq(legalDistrict.code)
                        .and(wds.date.eq(Expressions.dateTemplate(java.time.LocalDate.class, "cast({0} as date)", disasterAlert.createdAt)))
                )
                .where(disasterAlert.id.eq(alertId))
                .fetchOne();

        if (result == null) return Optional.empty();
        Double temp   = result.get(0, Double.class);
        Double precip = result.get(1, Double.class);
        Double wind   = result.get(2, Double.class);
        if (temp == null && precip == null && wind == null) return Optional.empty();
        return Optional.of(new AlertWeatherDto(temp, precip, wind));
    }
}
