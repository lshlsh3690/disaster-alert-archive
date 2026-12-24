import { QueryClient, QueryObserver, keepPreviousData } from "@tanstack/query-core";
import { isMapStatsPending } from "./statsPending";

/** 응답을 직접 풀어 줄 수 있는 가짜 통계 요청 */
function deferredFetch() {
  const pending: Array<(v: number) => void> = [];
  const fn = () => new Promise<number>((resolve) => pending.push(resolve));
  return { fn, resolveNext: (v: number) => pending.shift()?.(v) };
}

const tick = () => new Promise((r) => setTimeout(r, 0));

describe("isMapStatsPending — 기간을 바꿔 응답이 늦을 때", () => {
  it("이전 기간 값이 남아 있는 동안은 대기 상태이고, 새 응답이 오면 풀린다", async () => {
    const client = new QueryClient();
    const api = deferredFetch();
    const observer = new QueryObserver<number>(client, {
      queryKey: ["alert-stats-sido", { period: "week" }],
      queryFn: () => api.fn(),
      placeholderData: keepPreviousData,
    });
    const seen: Array<{ data: number | undefined; pending: boolean }> = [];
    const unsubscribe = observer.subscribe((r) => seen.push({ data: r.data, pending: isMapStatsPending(r) }));

    // 최근 7일: 처음 응답 전에는 값이 없으니 대기 중
    expect(isMapStatsPending(observer.getCurrentResult())).toBe(true);
    api.resolveNext(100);
    await tick();
    expect(observer.getCurrentResult().data).toBe(100);
    expect(isMapStatsPending(observer.getCurrentResult())).toBe(false);

    // 오늘로 전환: 응답을 늦춘다. 이전 값(100)이 남아 있지만 새 기간의 값이 아니므로 대기 상태여야 한다
    observer.setOptions({
      queryKey: ["alert-stats-sido", { period: "today" }],
      queryFn: () => api.fn(),
      placeholderData: keepPreviousData,
    });
    const during = observer.getCurrentResult();
    expect(during.data).toBe(100);
    expect(during.isPlaceholderData).toBe(true);
    expect(isMapStatsPending(during)).toBe(true);

    // 응답이 도착하면 새 기간의 값(2)으로 바뀌고 대기가 풀린다
    api.resolveNext(2);
    await tick();
    const after = observer.getCurrentResult();
    expect(after.data).toBe(2);
    expect(isMapStatsPending(after)).toBe(false);

    // 100 이 새 기간의 값처럼 "대기 아님"으로 보인 순간은 한 번도 없어야 한다
    expect(seen.filter((s) => s.data === 100 && !s.pending)).toHaveLength(1); // 최초 week 응답 직후 한 번뿐
    expect(seen.filter((s) => s.data === 100 && s.pending).length).toBeGreaterThan(0);
    unsubscribe();
    client.clear();
  });
});
