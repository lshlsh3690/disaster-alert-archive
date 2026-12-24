// 서버(SSR)와 브라우저의 시간대가 달라도 같은 날짜가 나오도록 한국 시간으로 고정해 날짜를 만든다.

/** 대시보드에서 고르는 기간. 최근 7일은 KST 오늘을 포함해 앞의 6일까지다(백엔드 DashboardWindow 와 같다). */
export type HomePeriod = "today" | "week";

/** 기간별 날짜 수. 버튼 순서도 이 순서를 따른다 */
export const PERIOD_DAYS: Record<HomePeriod, number> = { today: 1, week: 7 };
export const HOME_PERIODS = Object.keys(PERIOD_DAYS) as HomePeriod[];

const DAY_MS = 24 * 60 * 60 * 1000; // KST 는 일광절약시간이 없어 하루가 늘 24시간이다

const KST_DATE = new Intl.DateTimeFormat("en-CA", {
  timeZone: "Asia/Seoul",
  year: "numeric",
  month: "2-digit",
  day: "2-digit",
});

/**
 * 시각(ms)을 한국 날짜 "YYYY-MM-DD" 로 바꾼다.
 * 예: 2026-12-24T16:00Z(KST 12-25 01:00) → "2026-12-25"
 */
export function kstDate(ms: number): string {
  const p = Object.fromEntries(KST_DATE.formatToParts(new Date(ms)).map((x) => [x.type, x.value]));
  return `${p.year}-${p.month}-${p.day}`;
}

/**
 * 기간을 /alerts 와 통계 API 가 받는 시작일·종료일(한국 날짜, 양끝 포함)로 바꾼다.
 * 예: ("week", KST 2026-12-24 10:00) → { startDate: "2026-12-18", endDate: "2026-12-24" }
 */
export function kstPeriodRange(period: HomePeriod, ms: number): { startDate: string; endDate: string } {
  return { startDate: kstDate(ms - (PERIOD_DAYS[period] - 1) * DAY_MS), endDate: kstDate(ms) };
}
