import instance from "./axios";

jest.mock("./authApi", () => ({
  reissue: () => new Promise((_, reject) => setTimeout(() => reject(new Error("reissue 401")), 20)),
}));

// 401 만 돌려주는 가짜 서버
instance.defaults.adapter = async (config) => {
  const error = new Error("401") as Error & { config: unknown; response: unknown };
  error.config = config;
  error.response = { status: 401 };
  throw error;
};

const request = () =>
  instance.get("/api/v1/members/me", { headers: { "X-Auth-Required": "true" } }).then(
    () => "resolved",
    () => "rejected",
  );

const stillPending = new Promise((resolve) => setTimeout(() => resolve("pending"), 500));

it("재발급이 실패하면 대기 중이던 요청도 실패한다", async () => {
  const first = request();
  const waiting = request();

  expect(await first).toBe("rejected");
  expect(await Promise.race([waiting, stillPending])).toBe("rejected");
});
