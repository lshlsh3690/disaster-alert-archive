import { kstDate, kstPeriodRange } from "./kstDate";

// 실행 환경의 시간대(TZ)와 상관없이 같은 결과가 나와야 한다. TZ=UTC, TZ=America/Los_Angeles 로도 돌려 확인한다.
describe("kstDate", () => {
  it("UTC 15시 이후는 한국 날짜로 다음 날이다", () => {
    expect(kstDate(Date.parse("2026-12-24T14:59:59Z"))).toBe("2026-12-24");
    expect(kstDate(Date.parse("2026-12-24T15:00:00Z"))).toBe("2026-12-25");
  });
});

describe("kstPeriodRange", () => {
  it("오늘은 시작일과 종료일이 한국 날짜 하루다", () => {
    expect(kstPeriodRange("today", Date.parse("2026-12-24T01:00:00Z"))).toEqual({
      startDate: "2026-12-24",
      endDate: "2026-12-24",
    });
  });

  it("최근 7일은 한국 날짜 오늘을 포함해 6일 전부터다", () => {
    expect(kstPeriodRange("week", Date.parse("2026-12-24T01:00:00Z"))).toEqual({
      startDate: "2026-12-18",
      endDate: "2026-12-24",
    });
  });

  it("한국 자정 직후에는 한국 날짜 기준으로 범위가 넘어간다", () => {
    // UTC 로는 아직 12-24 지만 한국은 12-25 00:30 이다
    expect(kstPeriodRange("week", Date.parse("2026-12-24T15:30:00Z"))).toEqual({
      startDate: "2026-12-19",
      endDate: "2026-12-25",
    });
  });

  it("해가 바뀌는 범위도 이어진다", () => {
    expect(kstPeriodRange("week", Date.parse("2026-01-03T03:00:00Z"))).toEqual({
      startDate: "2025-12-28",
      endDate: "2026-01-03",
    });
  });
});
