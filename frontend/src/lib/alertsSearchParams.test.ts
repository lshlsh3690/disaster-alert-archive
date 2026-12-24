import { parseAlertsSearchForm, buildAlertsListParams, buildAlertsStatsParams } from "./alertsSearchParams";

// 한국 시간 2026-12-25 00:30. UTC 로는 아직 24일이라 서버 시간대로 날짜를 만들면 드러난다
const NOW = Date.parse("2026-12-24T15:30:00Z");

describe("parseAlertsSearchForm 의 날짜 기본값", () => {
  // /alerts 에 처음 들어오면(URL 에 날짜 키가 없으면) 메인 지도와 같은 최근 7일을 보여 준다.
  it("날짜 키가 URL 에 아예 없으면 한국 날짜 오늘을 포함한 최근 7일이다", () => {
    // sido 만 있고 startDate/endDate 키 자체가 없는 URL = 처음 들어온 상황
    const sp = new URLSearchParams("sido=경기도");

    const form = parseAlertsSearchForm(sp, NOW);

    expect(form.startDate).toBe("2026-12-19");
    expect(form.endDate).toBe("2026-12-25");
    // 날짜 외 필터는 그대로 유지된다
    expect(form.sido).toBe("경기도");
  });

  // 서버(page.tsx)는 searchParams 객체를, 브라우저는 URLSearchParams 를 넘긴다
  it("서버의 searchParams 객체와 브라우저의 URLSearchParams 가 같은 기본 기간을 만든다", () => {
    expect(parseAlertsSearchForm({}, NOW)).toEqual(parseAlertsSearchForm(new URLSearchParams(), NOW));
  });

  // 목록과 통계 요약이 다른 기간을 조회하면 건수가 어긋난다
  it("목록과 통계 요약의 조회 조건이 같은 기본 기간을 쓴다", () => {
    const form = parseAlertsSearchForm(new URLSearchParams(), NOW);
    const week = { startDate: "2026-12-19", endDate: "2026-12-25" };

    expect(buildAlertsListParams(form, 0, 10)).toMatchObject(week);
    expect(buildAlertsStatsParams(form)).toMatchObject(week);
  });

  // 사용자가 날짜를 지우고 검색하면 "전체 기간"이 돼야 한다. 키는 있는데 값만 빈 경우를
  // "키 없음"과 구분하지 못하면 지워도 다시 기본 기간으로 채워져 전체 기간을 볼 수 없다.
  it("날짜 키는 있는데 값이 비어 있으면 기본 기간으로 채우지 않고 전체 기간(undefined)이다", () => {
    // 검색 폼이 날짜를 비운 채 제출하면 ?startDate=&endDate= 형태가 된다
    const sp = new URLSearchParams("startDate=&endDate=");

    const form = parseAlertsSearchForm(sp, NOW);

    // undefined = 날짜 조건 없음 = 전체 기간
    expect(form.startDate).toBeUndefined();
    expect(form.endDate).toBeUndefined();
  });

  // 사용자가 직접 고른 기간은 기본 기간에 덮이면 안 된다.
  it("날짜가 URL 에 있으면 그 값을 그대로 쓴다", () => {
    // 기본 기간과 다른 날짜를 써서 기본값이 섞여 들어오는지 드러나게 한다
    const sp = new URLSearchParams("startDate=2026-11-01&endDate=2026-11-10");

    const form = parseAlertsSearchForm(sp, NOW);

    expect(form.startDate).toBe("2026-11-01");
    expect(form.endDate).toBe("2026-11-10");
  });
});
