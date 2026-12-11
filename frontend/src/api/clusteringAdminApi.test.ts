// jest 객체는 npm test 실행 시 자동 주입된다. alertApi.test.ts 와 같은 방식으로 axios 를 가짜로 바꿔
// 실제 요청 대신 "어떤 경로·파라미터로 불렀는지"와 "응답에서 무엇을 꺼냈는지"만 본다.
const mockGet = jest.fn();

jest.mock("./axios", () => ({
  __esModule: true,
  default: { get: (...args: unknown[]) => mockGet(...args) },
}));

import { fetchClusteringDailyChecks } from "./clusteringAdminApi";

describe("clusteringAdminApi", () => {
  // 서버는 ApiResponse({success, message, code, data}) 로 감싸 보내므로 호출자는 안쪽 data 만 받아야 한다.
  it("fetchClusteringDailyChecks 는 기간을 파라미터로 보내고 ApiResponse 의 data 를 꺼내 돌려준다", async () => {
    const body = { from: "2026-11-16", to: "2026-11-17", days: [{ date: "2026-11-17", recorded: false }] };
    mockGet.mockResolvedValue({ data: { success: true, message: "요청이 성공했습니다.", code: 200, data: body } });

    const result = await fetchClusteringDailyChecks("2026-11-16", "2026-11-17");

    expect(mockGet).toHaveBeenCalledWith(
      "/api/v1/admin/clustering/daily-checks",
      expect.objectContaining({ params: { from: "2026-11-16", to: "2026-11-17" } }),
    );
    expect(result).toEqual(body);
  });
});
