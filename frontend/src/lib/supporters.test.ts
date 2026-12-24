import { parseSupportersPage, toPublicSupporters } from "./supporters";

const support = (over: Record<string, unknown> = {}) => ({
  support_id: 1,
  support_note: "비공개일 수 있는 메시지",
  support_coffees: 3,
  support_coffee_price: "5.0000",
  support_visibility: 1,
  support_created_on: "2026-12-24 09:30:00",
  supporter_name: "김후원",
  support_email: "secret@example.com",
  payer_email: "secret@example.com",
  payer_name: "결제자 실명",
  is_refunded: null,
  ...over,
});

const shown = (records: unknown[]) => toPublicSupporters(records).supporters;

describe("toPublicSupporters", () => {
  it("이름과 날짜만 남기고 이메일·결제자·메시지·금액은 버린다", () => {
    expect(toPublicSupporters([support()])).toEqual({
      supporters: [{ name: "김후원", date: "2026-12-24" }],
      unknownCount: 0,
    });
  });

  it.each([
    ["비공개", { support_visibility: 0 }],
    ["숨김", { support_hidden: 1 }],
    ["환불", { is_refunded: 1 }],
    ["환불(true)", { is_refunded: true }],
    ["비공개인데 환불 여부는 없음", { support_visibility: 0, is_refunded: undefined }],
  ])("분명히 빠져야 하는 후원은 알 수 없음으로 세지 않는다: %s", (_, over) => {
    expect(toPublicSupporters([support(over)])).toEqual({ supporters: [], unknownCount: 0 });
  });

  it.each([
    ["공개 여부가 문자열", { support_visibility: "1" }],
    ["공개 여부가 true", { support_visibility: true }],
    ["공개 여부가 모르는 숫자", { support_visibility: 2 }],
    ["공개 여부가 없음", { support_visibility: undefined }],
    ["숨김 여부가 문자열", { support_hidden: "0" }],
    ["환불 여부가 없음", { is_refunded: undefined }],
    ["환불 여부가 문자열", { is_refunded: "0" }],
  ])("공개해도 되는지 알 수 없는 후원은 보여 주지 않고 센다: %s", (_, over) => {
    expect(toPublicSupporters([support(over), support()])).toEqual({
      supporters: [{ name: "김후원", date: "2026-12-24" }],
      unknownCount: 1,
    });
  });

  it("환불·숨김 값이 0, false, null 이면 정상 후원이다", () => {
    expect(shown([null, 0, false].map((v) => support({ is_refunded: v, support_hidden: v })))).toHaveLength(3);
  });

  it("이름이 비었거나 이메일이 들어 있으면 익명이다", () => {
    const names = [null, undefined, "", "   ", "kim@example.com", "김후원 <kim@example.com>", "kim@localhost"];
    for (const name of names) {
      expect(shown([support({ supporter_name: name })])).toEqual([{ name: null, date: "2026-12-24" }]);
    }
    expect(shown([support({ supporter_name: " @kim " })])[0].name).toBe("@kim");
  });

  it("최신순으로 정렬하고, 날짜를 알 수 없는 후원은 맨 뒤에 둔다", () => {
    const result = shown([
      support({ supporter_name: "날짜 없음", support_created_on: "0000-00-00 00:00:00" }),
      support({ supporter_name: "오래됨", support_created_on: "2025-01-02 00:00:00" }),
      support({ supporter_name: "같은 날 아침", support_created_on: "2026-12-24 08:00:00" }),
      support({ supporter_name: "같은 날 저녁", support_created_on: "2026-12-24 20:00:00" }),
    ]);
    expect(result).toEqual([
      { name: "같은 날 저녁", date: "2026-12-24" },
      { name: "같은 날 아침", date: "2026-12-24" },
      { name: "오래됨", date: "2025-01-02" },
      { name: "날짜 없음", date: null },
    ]);
  });
});

describe("parseSupportersPage", () => {
  it("후원자가 없다는 오류 본문은 빈 목록이다", () => {
    expect(parseSupportersPage({ error: "No supporters" })?.data).toEqual([]);
    expect(parseSupportersPage({ error_code: 0, reason: "No supporters" })?.data).toEqual([]);
  });

  it("그 밖에 목록이 없는 본문은 빈 목록으로 보지 않는다", () => {
    for (const body of [{ error: "Unauthenticated." }, { message: "Too Many Attempts." }, {}, [], null, "No supporters", { data: [] }]) {
      expect(parseSupportersPage(body)).toBeNull();
    }
  });
});
