package com.disaster.alert.alertapi.domain.disasteralert.dto;

import java.util.List;

/**
 * 재난문자 응답 한 번을 저장한 결과. 새 문자가 없는 회차와 수집에 실패한 회차는 둘 다 savedIds 가 비어 있어 succeeded 로 구분한다.
 *
 * <p>succeeded : 응답을 정상으로 받아, 읽어낸 새 문자를 모두 저장했는지
 * <p>일부 문자만 파싱에 실패한 회차는 성공으로 본다 (실패한 문자는 error 로그에만 남는다)
 * <p>true : 저장 완료, 새 문자 0건도 포함, false : API 오류 응답이거나, 문자를 하나도 읽지 못했거나, 저장하지 못한 문자가 있음
 * <p>savedIds : 새로 저장된 재난문자 id 목록 ([501, 502])
 */
public record SaveResult(boolean succeeded, List<Long> savedIds) {
}
