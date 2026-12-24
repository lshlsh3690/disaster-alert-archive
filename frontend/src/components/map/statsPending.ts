/** 통계 쿼리가 "새 응답을 기다리는 중"인지 판정에 쓰는 최소 모양. react-query 의 결과가 그대로 들어맞는다. */
export interface PendingLike {
  isPending: boolean;
  isPlaceholderData: boolean;
}

/**
 * 지도에 칠할 건수를 아직 모르는 상태인지 알려 준다.
 * 통계 쿼리는 keepPreviousData 라 기간이 바뀐 직후에도 이전 기간의 값이 남아 있으므로, 그 값을 새 기간의 값처럼 칠하지 않게 한다.
 * <p>예: 최근 7일 → 오늘로 바꾼 직후(이전 값 유지 중) → true, 응답이 도착한 뒤 → false
 */
export function isMapStatsPending(query: PendingLike): boolean {
  return query.isPending || query.isPlaceholderData;
}
