const TOKEN = "test-token-value";
const MINUTE = 60_000;
const support = (name: string, over: Record<string, unknown> = {}) => ({
  support_visibility: 1,
  is_refunded: null,
  supporter_name: name,
  support_created_on: "2026-12-24 09:30:00",
  ...over,
});
const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status });
const onePage = (...data: unknown[]) => () => json({ data, current_page: 1, last_page: 1 });

const fetchMock = jest.fn<Promise<Response>, [string, RequestInit]>();
let warn: jest.SpyInstance;
let clock: jest.SpyInstance;
let loadSupporters: typeof import("./supportersServer").loadSupporters;

beforeEach(async () => {
  jest.resetModules(); // 메모리에 기억한 결과가 다음 테스트로 넘어가지 않게 한다
  ({ loadSupporters } = await import("./supportersServer"));
  process.env.BMC_API_TOKEN = TOKEN;
  fetchMock.mockReset();
  global.fetch = fetchMock as unknown as typeof fetch;
  warn = jest.spyOn(console, "warn").mockImplementation(() => {});
  clock = jest.spyOn(Date, "now").mockReturnValue(0);
});
afterEach(() => {
  delete process.env.BMC_API_TOKEN;
  warn.mockRestore();
  clock.mockRestore();
});

/** page 별 응답을 정한다. 정하지 않은 쪽을 요청하면 실패한다 */
const respond = (pages: Record<number, () => Response>) =>
  fetchMock.mockImplementation(async (url) => pages[Number(new URL(url).searchParams.get("page"))]());
const names = async () => (await loadSupporters())?.map((s) => s.name) ?? null;

describe("loadSupporters: 응답 읽기", () => {
  it("모든 쪽을 읽어 합친다", async () => {
    respond({
      1: () => json({ data: [support("가")], current_page: 1, last_page: 2 }),
      2: () => json({ data: [support("나")], current_page: 2, last_page: 2 }),
    });
    expect(await names()).toEqual(["가", "나"]);
    expect(fetchMock.mock.calls[0][1].headers).toMatchObject({ Authorization: `Bearer ${TOKEN}` });
  });

  it.each([
    ["후원이 없음", () => json({ error: "No supporters" })],
    ["모두 비공개·환불", onePage(support("가", { support_visibility: 0 }), support("나", { is_refunded: 1 }))],
  ])("공개 후원자가 없으면 null 이 아니라 빈 목록이다: %s", async (_, response) => {
    respond({ 1: response });
    expect(await loadSupporters()).toEqual([]);
    expect(warn).not.toHaveBeenCalled();
  });

  it("공개 여부를 알 수 없는 후원뿐이면 빈 목록이 아니라 null 이다", async () => {
    respond({ 1: onePage(support("가", { support_visibility: "1" }), support("나", { support_visibility: 0 })) });
    expect(await loadSupporters()).toBeNull();
    expect(warn).toHaveBeenCalledTimes(1);
  });

  it("일부만 공개 여부를 알 수 없으면 그 후원만 빼고 경고를 남긴다", async () => {
    respond({ 1: onePage(support("가", { is_refunded: undefined }), support("나")) });
    expect(await names()).toEqual(["나"]);
    expect(warn).toHaveBeenCalledTimes(1);
  });

  it.each([
    ["HTTP 오류", () => json({ data: [], current_page: 2, last_page: 2 }, 500)],
    ["로그인 화면으로 이동", () => new Response(null, { status: 302 })],
    ["JSON 이 아닌 본문", () => new Response("<html>")],
    ["같은 쪽이 다시 옴", () => json({ data: [support("가")], current_page: 1, last_page: 2 })],
    ["2쪽에서 후원자 없음", () => json({ error: "No supporters" })],
  ])("뒤쪽을 읽지 못하면 앞쪽만 보여 주지 않고 null 이다: %s", async (_, secondPage) => {
    respond({ 1: () => json({ data: [support("가")], current_page: 1, last_page: 2 }), 2: secondPage });
    expect(await loadSupporters()).toBeNull();
    expect(warn).toHaveBeenCalledTimes(1);
  });

  it("쪽수가 상한을 넘으면 null 이다", async () => {
    respond({ 1: () => json({ data: [support("가")], current_page: 1, last_page: 999 }) });
    expect(await loadSupporters()).toBeNull();
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it.each([
    ["요청 예외", () => { throw new TypeError(`Headers.append: "Bearer ${TOKEN}" is an invalid header value.`); }],
    ["JSON 예외", () => new Response("secret@example.com")],
  ])("실패 로그에 토큰과 응답 본문을 남기지 않는다: %s", async (_, response) => {
    respond({ 1: response });
    await loadSupporters();
    expect(warn).toHaveBeenCalledTimes(1);
    expect(warn.mock.calls[0].join()).not.toMatch(/test-token|secret/);
  });
});

describe("loadSupporters: 토큰 없음", () => {
  it("요청하지 않고 null 이며, 경고는 한 번만 남긴다", async () => {
    process.env.BMC_API_TOKEN = " ";
    expect(await loadSupporters()).toBeNull();
    clock.mockReturnValue(120 * MINUTE);
    expect(await loadSupporters()).toBeNull();
    expect(fetchMock).not.toHaveBeenCalled();
    expect(warn).toHaveBeenCalledTimes(1);
  });
});

describe("loadSupporters: 캐시", () => {
  it("1시간 안에는 다시 요청하지 않고, 지나면 기다려서 새 목록을 준다", async () => {
    respond({ 1: onePage(support("가")) });
    expect(await names()).toEqual(["가"]);
    respond({ 1: onePage(support("나")) });

    clock.mockReturnValue(60 * MINUTE - 1);
    expect(await names()).toEqual(["가"]);
    expect(fetchMock).toHaveBeenCalledTimes(1);

    clock.mockReturnValue(60 * MINUTE);
    expect(await names()).toEqual(["나"]);
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it("만료 뒤 갱신에 실패하면 옛 목록을 보여 주지 않고, 1분 뒤에 다시 요청한다", async () => {
    respond({ 1: onePage(support("그사이 비공개로 바꾼 사람")) });
    await loadSupporters();
    respond({ 1: () => json({}, 500) });

    clock.mockReturnValue(60 * MINUTE);
    expect(await loadSupporters()).toBeNull();
    clock.mockReturnValue(61 * MINUTE - 1);
    expect(await loadSupporters()).toBeNull();
    expect(fetchMock).toHaveBeenCalledTimes(2);
    expect(warn).toHaveBeenCalledTimes(1);

    respond({ 1: onePage(support("나")) });
    clock.mockReturnValue(61 * MINUTE);
    expect(await names()).toEqual(["나"]);
    expect(fetchMock).toHaveBeenCalledTimes(3);
  });

  it("동시에 온 방문은 요청 하나를 함께 쓴다", async () => {
    respond({ 1: onePage(support("가")) });
    const results = await Promise.all([names(), names(), names()]);
    expect(results).toEqual([["가"], ["가"], ["가"]]);
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });
});
