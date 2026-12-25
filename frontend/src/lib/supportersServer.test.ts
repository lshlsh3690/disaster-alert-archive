jest.mock("server-only", () => ({}), { virtual: true });
import { loadSupporters } from "./supportersServer";

const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status });
const fetchMock = jest.fn<Promise<Response>, [string, RequestInit]>();

beforeEach(() => {
  fetchMock.mockReset();
  global.fetch = fetchMock as unknown as typeof fetch;
  jest.spyOn(console, "warn").mockImplementation(() => {});
});

describe("loadSupporters", () => {
  it("백엔드 목록을 그대로 돌려주고, 없으면 빈 목록이다", async () => {
    fetchMock.mockResolvedValue(json({ data: { supporters: [{ name: null, date: "2026-12-25" }] } }));
    expect(await loadSupporters()).toEqual([{ name: null, date: "2026-12-25" }]);
    fetchMock.mockResolvedValue(json({ data: { supporters: [] } }));
    expect(await loadSupporters()).toEqual([]);
  });

  it.each([
    ["HTTP 오류", () => json({}, 500)],
    ["모르는 형식", () => json({ data: {} })],
  ])("불러오지 못하면 null 이다: %s", async (_, response) => {
    fetchMock.mockResolvedValue(response());
    expect(await loadSupporters()).toBeNull();
  });
});
