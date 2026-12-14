// jest 객체는 npm test 실행 시 자동 주입된다. alertApi.test.ts 와 같은 방식으로 axios 를 가짜로 바꿔
// 실제 요청 대신 "어떤 경로·파라미터로 불렀는지"와 "응답에서 무엇을 꺼냈는지"만 본다.
const mockGet = jest.fn();

jest.mock("./axios", () => ({
  __esModule: true,
  default: { get: (...args: unknown[]) => mockGet(...args) },
}));

import {
  fetchClusteringDailyChecks,
  fetchClusteringDailyScoreDisagreements,
  fetchClusteringDailyScores,
} from "./clusteringAdminApi";

// 서버는 ApiResponse({success, message, code, data}) 로 감싸 보낸다
const wrap = (data: unknown) => ({ data: { success: true, message: "요청이 성공했습니다.", code: 200, data } });

// 인증이 필요한 요청 표시가 빠지면 access 토큰이 만료됐을 때 재발급 후 재시도가 일어나지 않는다
const AUTH = { "X-Auth-Required": "true" };

describe("clusteringAdminApi", () => {
  beforeEach(() => {
    mockGet.mockReset();
  });

  // 호출자는 안쪽 data 만 받아야 한다.
  it("fetchClusteringDailyChecks 는 기간을 파라미터로 보내고 ApiResponse 의 data 를 꺼내 돌려준다", async () => {
    const body = { from: "2026-11-16", to: "2026-11-17", days: [{ date: "2026-11-17", recorded: false }] };
    mockGet.mockResolvedValue(wrap(body));

    const result = await fetchClusteringDailyChecks("2026-11-16", "2026-11-17");

    expect(mockGet).toHaveBeenCalledWith(
      "/api/v1/admin/clustering/daily-checks",
      expect.objectContaining({ params: { from: "2026-11-16", to: "2026-11-17" } }),
    );
    expect(result).toEqual(body);
  });

  it("fetchClusteringDailyScores 는 기간을 인증 요청으로 보내고, 표본인 날·옛 기록·기록 없는 날을 그대로 돌려준다", async () => {
    const body = {
      from: "2026-12-01",
      to: "2026-12-13",
      days: [
        {
          date: "2026-12-12",
          status: "SCORED",
          incidentCount: 8,
          pairCount: 300,
          candidatePairCount: 12122,
          correctlyMerged: 290,
          overMerged: 2,
          missed: 1,
          unsureCount: 7,
          formatFailureCount: 0,
          judge: { version: "v3", model: "gpt-4o" },
        },
        { date: "2026-12-11", status: "NO_RECORD" },
        {
          date: "2026-12-10",
          status: "SCORED",
          incidentCount: 3,
          pairCount: 2,
          candidatePairCount: null,
          correctlyMerged: 2,
          overMerged: 0,
          missed: 0,
          unsureCount: 0,
          formatFailureCount: 0,
          judge: { version: "v2", model: "gpt-4o-mini" },
        },
      ],
    };
    mockGet.mockResolvedValue(wrap(body));

    const result = await fetchClusteringDailyScores("2026-12-01", "2026-12-13");

    expect(mockGet).toHaveBeenCalledWith("/api/v1/admin/clustering/daily-scores", {
      params: { from: "2026-12-01", to: "2026-12-13" },
      headers: AUTH,
    });
    expect(result).toEqual(body);
  });

  it("fetchClusteringDailyScoreDisagreements 는 날짜를 경로에 넣어 인증 요청으로 보내고 쌍 목록을 돌려준다", async () => {
    const body = {
      date: "2026-12-12",
      pairs: [
        {
          kind: "OVER_MERGED",
          judgeVerdict: "DIFF",
          eventA: 123,
          eventB: 123,
          alertA: { id: 1, sentAt: "2026-12-12T09:10:00", disasterType: "화재", regionNames: ["경기도 화성시"], body: "가" },
          alertB: { id: 2, sentAt: "2026-12-12T11:00:00", disasterType: "화재", regionNames: ["경기도 화성시"], body: "나" },
        },
        {
          kind: "MISSED",
          judgeVerdict: "SAME",
          eventA: 124,
          eventB: null,
          alertA: { id: 3, sentAt: "2026-12-12T13:00:00", disasterType: "교통", regionNames: ["서울특별시 강남구"], body: "다" },
          alertB: { id: 4, sentAt: "2026-12-12T13:30:00", disasterType: "교통", regionNames: [], body: "라" },
        },
      ],
    };
    mockGet.mockResolvedValue(wrap(body));

    const result = await fetchClusteringDailyScoreDisagreements("2026-12-12");

    expect(mockGet).toHaveBeenCalledWith("/api/v1/admin/clustering/daily-scores/2026-12-12/disagreements", {
      headers: AUTH,
    });
    expect(result).toEqual(body);
  });
});
