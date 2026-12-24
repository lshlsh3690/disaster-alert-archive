import { z } from "zod";

// Buy Me a Coffee 후원자 응답에서 공개해도 되는 값만 남기는 규칙.
// 공식 문서에 응답 형식이 없어 공개된 클라이언트들의 예제 응답을 따랐다. 예상과 다른 값은 보여 주지 않는 쪽으로 판단한다.

/** 화면에 보내는 값은 이 둘뿐이다. name 이 null 이면 익명, date 가 null 이면 날짜를 알 수 없는 후원이다. */
export type Supporter = { name: string | null; date: string | null };

const ZSupportersPage = z.object({
  data: z.array(z.unknown()),
  current_page: z.number().int(),
  last_page: z.number().int(),
});
export type SupportersPage = z.infer<typeof ZSupportersPage>;

const NO_SUPPORTERS = z.literal("No supporters");
const ZNoSupporters = z.union([z.object({ error: NO_SUPPORTERS }), z.object({ reason: NO_SUPPORTERS })]);

// 후원한 사람이 비공개로 했거나 환불한 것이 분명한 후원. 1 = 공개, 0 = 비공개
const ZExcludedSupport = z.union([
  z.object({ support_visibility: z.literal(0) }),
  z.object({ support_hidden: z.literal([1, true]) }),
  z.object({ is_refunded: z.literal([1, true]) }),
]);

const ZPublicSupport = z.object({
  support_visibility: z.literal(1),
  support_hidden: z.literal([0, false, null]).optional(), // 없는 응답이 많다
  is_refunded: z.literal([0, false, null]), // 예제 응답에서 정상 후원은 null 이다
  supporter_name: z.string().catch(""),
  support_created_on: z.string().regex(/^20\d{2}-\d{2}-\d{2}/).catch(""),
});

/**
 * 응답 본문 한 쪽을 읽는다. 모르는 형식이면 null 이다.
 * 후원이 한 건도 없으면 목록 대신 "No supporters" 오류 본문이 오므로 이것만 빈 목록으로 본다.
 * 예: { error: "No supporters" } → { data: [], current_page: 1, last_page: 1 }
 */
export function parseSupportersPage(body: unknown): SupportersPage | null {
  if (ZNoSupporters.safeParse(body).success) return { data: [], current_page: 1, last_page: 1 };
  return ZSupportersPage.safeParse(body).data ?? null;
}

/**
 * 공개이고 환불되지 않은 후원만 최신순으로 남기고, 이름과 날짜 외의 값은 버린다.
 * 공개인지 비공개인지 알 수 없는 후원은 보여 주지 않고 unknownCount 로 센다. 이 값이 있으면 목록이 비었어도 후원자가 없다고 말할 수 없다.
 * 날짜는 응답에 시간대가 없어 변환하지 않고 앞 10자리를 그대로 쓴다.
 * 예: [{ supporter_name: "김후원", support_created_on: "2026-12-24 09:30:00", ... }] → supporters: [{ name: "김후원", date: "2026-12-24" }]
 */
export function toPublicSupporters(records: unknown[]): { supporters: Supporter[]; unknownCount: number } {
  const candidates = records.filter((record) => !ZExcludedSupport.safeParse(record).success);
  const publicSupports = candidates.flatMap((record) => ZPublicSupport.safeParse(record).data ?? []);
  return {
    supporters: publicSupports
      .sort((a, b) => b.support_created_on.localeCompare(a.support_created_on))
      .map((support) => ({
        name: toDisplayName(support.supporter_name),
        date: support.support_created_on.slice(0, 10) || null,
      })),
    unknownCount: candidates.length - publicSupports.length,
  };
}

/** 이름 칸이 비었거나 이메일이 들어 있으면 익명(null)으로 바꾼다. 예: "kim@example.com" → null */
function toDisplayName(raw: string): string | null {
  const name = raw.trim();
  return name === "" || /\S@\S/.test(name) ? null : name;
}
