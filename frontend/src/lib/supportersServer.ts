import "server-only";
import { ZSupportersResponse, type Supporter } from "./supporters";

const API_BASE = process.env.BASE_API_URL ?? "https://api.disaster-alert-archive.co.kr";
const TIMEOUT_MS = 5000;

/**
 * 공개 후원자 목록(최신순)을 백엔드에서 읽는다. 불러오지 못하면 null 이고, 후원자가 없는 [] 와 구분한다.
 */
export async function loadSupporters(): Promise<Supporter[] | null> {
  try {
    // 환불·숨김이 바로 반영되게 캐시하지 않는다
    const res = await fetch(`${API_BASE}/api/v1/supporters`, { cache: "no-store", signal: AbortSignal.timeout(TIMEOUT_MS) });
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    return ZSupportersResponse.parse(await res.json()).data.supporters;
  } catch (e) {
    console.warn(`[supporters] 후원자 목록을 불러오지 못함: ${(e as Error).message}`);
    return null;
  }
}
