import type { ClusteringDailyScoreDay } from "@/api/clusteringAdminApi";
import { DAILY_SCORE_COLUMNS, canExpandDailyScore, dailyScoreCells, formatPairCount, samplingNote } from "./_format";

const scored = (overrides: Partial<ClusteringDailyScoreDay> = {}): ClusteringDailyScoreDay => ({
  date: "2026-12-12",
  status: "SCORED",
  incidentCount: 8,
  pairCount: 11,
  correctlyMerged: 7,
  overMerged: 2,
  missed: 1,
  unsureCount: 1,
  formatFailureCount: 0,
  judge: { version: "v3", model: "gpt-4o" },
  ...overrides,
});

const noRecord: ClusteringDailyScoreDay = { date: "2026-12-11", status: "NO_RECORD" };

describe("일일 채점 표시 규칙", () => {
  it("열은 사건 알림, 판정한 쌍, 과병합, 과소병합, 판사 순이다", () => {
    expect(DAILY_SCORE_COLUMNS.map((c) => c.header)).toEqual(["사건 알림", "판정한 쌍", "과병합", "과소병합", "판사(버전·모델)"]);
  });

  it("채점한 날은 건수와 판사 버전·모델을 칸마다 보인다", () => {
    expect(dailyScoreCells(scored())).toEqual(["8", "11", "2", "1", "v3 · gpt-4o"]);
  });

  it("기록 없는 날은 칸 대신 null 이고, 채점한 날의 0건은 '0' 으로 보여 둘이 구별된다", () => {
    expect(dailyScoreCells(noRecord)).toBeNull();
    expect(dailyScoreCells(scored({ incidentCount: 0, pairCount: 0, overMerged: 0, missed: 0 }))).toEqual([
      "0",
      "0",
      "0",
      "0",
      "v3 · gpt-4o",
    ]);
  });

  it("판사 모델을 모르면 버전만 보인다", () => {
    expect(dailyScoreCells(scored({ judge: { version: "v9" } }))?.[4]).toBe("v9");
  });

  it("판정한 쌍은 후보 쌍 수가 없거나(옛 기록) 같으면 판정한 쌍 수만 보인다", () => {
    expect(formatPairCount(scored({ pairCount: 11 }))).toBe("11");
    expect(formatPairCount(scored({ pairCount: 11, candidatePairCount: null }))).toBe("11");
    expect(formatPairCount(scored({ pairCount: 2345, candidatePairCount: 2345 }))).toBe("2,345");
  });

  it("후보 쌍이 판정한 쌍보다 많으면(표본) '판정한 쌍 / 후보 쌍' 으로 표의 칸에 보인다", () => {
    const sampled = scored({ pairCount: 300, candidatePairCount: 12122 });
    expect(formatPairCount(sampled)).toBe("300 / 12,122");
    expect(dailyScoreCells(sampled)?.[1]).toBe("300 / 12,122");
  });

  it("기록 없는 날의 판정한 쌍은 '-' 이다", () => {
    expect(formatPairCount(noRecord)).toBe("-");
  });

  it("표본인 날만 몇 개 중 몇 개를 골랐는지 한 문장으로 알린다", () => {
    expect(samplingNote(scored({ pairCount: 300, candidatePairCount: 12122 }))).toBe(
      "후보 쌍 12,122개 중 300개를 무작위로 골라 판정했습니다.",
    );
    expect(samplingNote(scored({ pairCount: 11, candidatePairCount: 11 }))).toBeNull();
    expect(samplingNote(scored({ pairCount: 11 }))).toBeNull();
    expect(samplingNote(noRecord)).toBeNull();
  });

  it("판정한 쌍이 1개 이상인 날은 불일치가 없어도 펼칠 수 있다(모르겠음·형식 실패 건수를 봐야 한다)", () => {
    expect(canExpandDailyScore(scored({ pairCount: 11, overMerged: 2, missed: 0 }))).toBe(true);
    expect(canExpandDailyScore(scored({ pairCount: 11, overMerged: 0, missed: 0, unsureCount: 11 }))).toBe(true);
    expect(canExpandDailyScore(scored({ pairCount: 0, overMerged: 0, missed: 0 }))).toBe(false);
    expect(canExpandDailyScore(noRecord)).toBe(false);
  });
});
