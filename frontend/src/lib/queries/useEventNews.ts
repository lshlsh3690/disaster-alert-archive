import { useQuery } from "@tanstack/react-query";
import { fetchEventNews } from "@/api/newsApi";

/** 사건 관련 기사. 출처 실패는 서버가 200 + UNAVAILABLE 로 주므로 재시도하지 않는다. sn 이 없으면 부르지 않는다. */
export function useEventNews(sn: number | null | undefined) {
  return useQuery({
    queryKey: ["eventNews", sn],
    queryFn: () => fetchEventNews(sn!),
    enabled: sn != null,
    retry: false,
    staleTime: 5 * 60 * 1000,
  });
}
