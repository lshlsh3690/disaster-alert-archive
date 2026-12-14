import type { ClusteringDailyScoreDay } from "@/api/clusteringAdminApi";

// 관리자 클러스터링 화면의 표시 규칙 모음. 숫자는 서버가 계산한 값을 그대로 쓰고 여기서는 글자로만 바꾼다.

const KST_DATE = new Intl.DateTimeFormat("en-US", { timeZone: "Asia/Seoul", year: "numeric", month: "2-digit", day: "2-digit" });

/** 조회 범위 상한(양 끝 포함) — 서버 MAX_RANGE_DAYS 와 같다. */
export const MAX_RANGE_DAYS = 366;

/**
 * 한국 시간 기준 날짜(yyyy-MM-dd). 구조 검사 날짜가 KST 날짜라 브라우저 시간대와 무관하게 맞춘다.
 * 로케일 출력 형식(예: en-CA 의 yyyy-MM-dd)에 기대지 않고 연·월·일을 꺼내 직접 조립한다.
 */
export function kstDate(date: Date): string {
  const part = (type: string) => KST_DATE.formatToParts(date).find((p) => p.type === type)?.value ?? "";
  return `${part("year")}-${part("month")}-${part("day")}`;
}

/** yyyy-MM-dd 에 days 일을 더한 날짜(음수면 뺀다). */
export function addDays(ymd: string, days: number): string {
  const d = new Date(`${ymd}T00:00:00Z`);
  d.setUTCDate(d.getUTCDate() + days);
  return d.toISOString().slice(0, 10);
}

/** 끝을 시작 이상, 시작 + 365일 이하로 맞춘다(시작을 바꿨을 때). */
export function clampEnd(from: string, to: string): string {
  const max = addDays(from, MAX_RANGE_DAYS - 1);
  return to < from ? from : to > max ? max : to;
}

/** 시작을 끝 이하, 끝 - 365일 이상으로 맞춘다(끝을 바꿨을 때). */
export function clampStart(from: string, to: string): string {
  const min = addDays(to, -(MAX_RANGE_DAYS - 1));
  return from > to ? to : from < min ? min : from;
}

/** 기본 범위: 오늘(아직 검사 전) 제외 최근 30일. */
export function defaultRange(now = new Date()): { from: string; to: string } {
  const to = addDays(kstDate(now), -1);
  return { from: addDays(to, -29), to };
}

/** 서버 시각(yyyy-MM-ddTHH:mm:ss, KST)을 "MM-dd HH:mm" 으로. */
export function formatDateTime(value: string | null | undefined): string {
  if (!value) return "-";
  return value.replace("T", " ").slice(5, 16);
}

export function formatNumber(value: number | null | undefined): string {
  return value === null || value === undefined ? "-" : value.toLocaleString("ko-KR");
}

/** 판정한 쌍 칸 글자. 표본인 날은 "판정한 쌍 / 후보 쌍"(예: "300 / 12,122"), 기록 없는 날은 "-". */
export function formatPairCount(day: ClusteringDailyScoreDay): string {
  const pairs = formatNumber(day.pairCount);
  return isSampled(day) ? `${pairs} / ${formatNumber(day.candidatePairCount)}` : pairs;
}

/** 표본인 날의 안내 한 문장. 표본이 아니면 null. */
export function samplingNote(day: ClusteringDailyScoreDay): string | null {
  if (!isSampled(day)) return null;
  return `후보 쌍 ${formatNumber(day.candidatePairCount)}개 중 ${formatNumber(day.pairCount)}개를 무작위로 골라 판정했습니다.`;
}

// 후보 쌍이 판정한 쌍보다 많으면 하루 상한에 걸려 표본을 판정한 날이다. 옛 기록은 후보 쌍 수가 없다
function isSampled(day: ClusteringDailyScoreDay): boolean {
  return day.candidatePairCount != null && day.pairCount != null && day.candidatePairCount > day.pairCount;
}

/** 일일 채점 표에서 날짜 다음에 오는 열. 머리글과 칸 글자를 한곳에 둔다. */
export const DAILY_SCORE_COLUMNS: { header: string; cell: (day: ClusteringDailyScoreDay) => string }[] = [
  { header: "사건 알림", cell: (d) => formatNumber(d.incidentCount) },
  { header: "판정한 쌍", cell: formatPairCount },
  { header: "과병합", cell: (d) => formatNumber(d.overMerged) },
  { header: "과소병합", cell: (d) => formatNumber(d.missed) },
  { header: "판사(버전·모델)", cell: (d) => (d.judge ? [d.judge.version, d.judge.model].filter(Boolean).join(" · ") : "-") },
];

/**
 * 일일 채점 한 날의 칸 글자(DAILY_SCORE_COLUMNS 순서). 기록 없는 날은 null 이고 화면은 "-" 한 칸으로 그린다.
 * 채점한 날의 0건은 "0" 이라 기록 없음과 구별된다.
 */
export function dailyScoreCells(day: ClusteringDailyScoreDay): string[] | null {
  return day.status === "NO_RECORD" ? null : DAILY_SCORE_COLUMNS.map((c) => c.cell(day));
}

/**
 * 판정한 쌍이 1개 이상인 날은 펼쳐 볼 수 있다. 불일치가 0건이어도 모르겠음·형식 실패 건수는 펼침 영역에만 있다.
 * <p>예: 11쌍이 모두 모르겠음(과병합 0, 과소병합 0) → true, 기록 없는 날 → false
 */
export function canExpandDailyScore(day: ClusteringDailyScoreDay): boolean {
  return day.status === "SCORED" && (day.pairCount ?? 0) > 0;
}
