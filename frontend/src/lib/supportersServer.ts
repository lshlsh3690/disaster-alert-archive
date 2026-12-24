import "server-only";
import { parseSupportersPage, toPublicSupporters, type Supporter } from "./supporters";

const SUPPORTERS_URL = "https://developers.buymeacoffee.com/api/v1/supporters";
const MAX_PAGES = 20;
const TIMEOUT_MS = 5000; // 모든 쪽을 합친 제한 시간
const CACHE_MS = 60 * 60 * 1000;
const RETRY_AFTER_MS = 60 * 1000; // 누구나 여는 페이지라, 실패한 동안 방문마다 요청이 나가지 않게 한다

// 마지막 결과를 메모리에만 둔다. 실패(null)도 짧게 기억한다.
// Next 의 unstable_cache 는 갱신에 실패하면 옛 목록을 기한 없이 돌려줘, 그사이 비공개로 바꾸거나 환불한 사람이 계속 보인다.
let cached: { list: Supporter[] | null; expiresAt: number } | null = null;
let inFlight: Promise<Supporter[] | null> | null = null; // 동시에 온 방문은 요청 하나를 함께 기다린다
let warnedNoToken = false;

/**
 * 공개 후원자 목록(최신순)을 돌려준다. 토큰이 없거나 불러오지 못하면 null 이고, 공개 후원자가 없는 [] 와 구분한다.
 */
export async function loadSupporters(): Promise<Supporter[] | null> {
  const token = process.env.BMC_API_TOKEN?.trim();
  if (!token) {
    if (!warnedNoToken) console.warn("[supporters] BMC_API_TOKEN 이 없어 후원자 목록을 보여 주지 않음");
    warnedNoToken = true;
    return null;
  }
  if (cached && Date.now() < cached.expiresAt) return cached.list;
  inFlight ??= refresh(token).finally(() => {
    inFlight = null;
  });
  return inFlight;
}

async function refresh(token: string): Promise<Supporter[] | null> {
  let list: Supporter[] | null = null;
  try {
    list = await fetchSupporters(token);
  } catch (e) {
    console.warn(`[supporters] 후원자 목록을 불러오지 못함: ${(e as Error).message}`);
  }
  cached = { list, expiresAt: Date.now() + (list ? CACHE_MS : RETRY_AFTER_MS) };
  return list;
}

/** 모든 쪽을 읽는다. 한 쪽이라도 읽지 못하면 일부만 돌려주지 않고 예외를 던진다. */
async function fetchSupporters(token: string): Promise<Supporter[]> {
  const signal = AbortSignal.timeout(TIMEOUT_MS);
  const records: unknown[] = [];
  for (let page = 1, lastPage = 1; page <= lastPage; page++) {
    const parsed = parseSupportersPage(await fetchPage(page, token, signal));
    if (parsed?.current_page !== page) throw new Error(`${page}쪽 응답 형식이 예상과 다름`);
    lastPage = parsed.last_page;
    if (lastPage > MAX_PAGES) throw new Error(`전체 ${lastPage}쪽이 상한 ${MAX_PAGES}쪽을 넘음`);
    records.push(...parsed.data);
  }

  const { supporters, unknownCount } = toPublicSupporters(records);
  if (unknownCount > 0) {
    const reason = `후원 ${records.length}건 중 ${unknownCount}건의 공개 여부를 알 수 없음`;
    if (supporters.length === 0) throw new Error(reason);
    console.warn(`[supporters] ${reason}`);
  }
  return supporters;
}

async function fetchPage(page: number, token: string, signal: AbortSignal): Promise<unknown> {
  const res = await fetch(`${SUPPORTERS_URL}?page=${page}`, {
    headers: { Authorization: `Bearer ${token}`, Accept: "application/json" },
    cache: "no-store", // 응답에 이메일·결제자 이름이 있어 .next/cache 에 파일로 남기지 않는다
    redirect: "manual", // 토큰이 틀리면 로그인 화면으로 돌려보내므로 따라가지 않고 실패로 본다
    signal,
  }).catch(rethrowNameOnly);
  if (!res.ok) throw new Error(`${page}쪽 HTTP ${res.status}`);
  return res.json().catch(rethrowNameOnly);
}

/** fetch·JSON 예외 문구에는 토큰이나 응답 본문 일부가 들어갈 수 있어 예외 이름만 남긴다. */
function rethrowNameOnly(e: unknown): never {
  throw new Error(`요청 실패(${(e as Error)?.name})`);
}
