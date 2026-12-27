package com.disaster.alert.alertapi.domain.common.exception;

import lombok.RequiredArgsConstructor;
import lombok.Getter;

@Getter
@RequiredArgsConstructor
public enum ErrorCode {
    INVALID_REQUEST(400, "C001", "잘못된 요청입니다."),
    VALIDATION_FAILED(400, "C002", "요청 값 검증에 실패했습니다."),
    JSON_PARSE_ERROR(400, "C003", "요청 본문을 해석할 수 없습니다."),

    ENDPOINT_NOT_FOUND(404, "C404", "요청한 주소를 찾을 수 없습니다."),
    METHOD_NOT_ALLOWED(405, "C405", "지원하지 않는 요청 방식입니다."),
    UNSUPPORTED_MEDIA_TYPE(415, "C415", "지원하지 않는 Content-Type 입니다."),

    AUTH_INVALID_CREDENTIALS(401, "A101", "이메일 또는 비밀번호가 일치하지 않습니다."),
    EMAIL_NOT_VERIFIED(400, "A102", "이메일 인증이 완료되지 않았습니다."),
    PASSWORD_MISMATCH(400, "A103", "비밀번호와 비밀번호 확인이 일치하지 않습니다."),
    INVALID_EMAIL_VERIFICATION_CODE(400, "A104", "인증 코드가 일치하지 않거나 만료되었습니다."),
    INVALID_REFRESH_TOKEN(401, "A105", "Refresh Token이 유효하지 않습니다."),
    REFRESH_TOKEN_NOT_FOUND(404, "A106", "Refresh Token을 찾을 수 없습니다."),
    UNAUTHORIZED(401, "A107", "인증되지 않은 사용자입니다."),
    FORBIDDEN(403, "A108", "권한이 없습니다."),

    USER_ALERT_NOT_FOUND(404, "A109", "사용자 재난 알림을 찾을 수 없습니다."),
    NOTIFICATION_LOG_NOT_FOUND(404, "NL404", "알림 내역을 찾을 수 없습니다."),
    FCM_TOKEN_FORBIDDEN(403, "FCM403", "본인 소유의 FCM 토큰만 삭제할 수 있습니다."),

    DISASTER_ALERT_NOT_FOUND(404, "D404", "공식 재난문자를 찾을 수 없습니다."),
    EVENT_NOT_FOUND(404, "EV404", "재난 이벤트를 찾을 수 없습니다."),
    COMMENT_NOT_FOUND(404, "CM404", "댓글을 찾을 수 없습니다."),

    CLUSTERING_DASHBOARD_RANGE_INVALID(400, "CD400", "조회 범위가 올바르지 않습니다."),
    EVAL_LABEL_NOT_FOUND(404, "EL404", "평가 셋 라벨을 찾을 수 없습니다."),


    DUPLICATE_EMAIL(409, "M401", "이미 사용 중인 이메일입니다."),
    DUPLICATE_NICKNAME(409, "M402", "이미 사용 중인 닉네임입니다."),

    MEMBER_NOT_FOUND(404, "M404", "회원을 찾을 수 없습니다."),

    LEGAL_DISTRICT_NOT_FOUND(404, "LD404", "존재하지 않는 지역 코드입니다."),

    OPEN_API_TOKEN_NOT_FOUND(404, "OA404", "OpenAPI Token을 찾을 수 없습니다."),
    INVALID_OPEN_API_TOKEN(401, "OA401", "OpenAPI Token이 유효하지 않습니다."),

    WEBHOOK_SIGNATURE_INVALID(401, "BMC401", "웹훅 서명이 올바르지 않습니다."),
    WEBHOOK_PAYLOAD_TOO_LARGE(413, "BMC413", "웹훅 본문이 너무 큽니다."),

    FAVORITE_REGION_ALREADY_EXISTS(409, "MR409", "이미 등록된 관심 지역입니다."),
    FAVORITE_REGION_NOT_FOUND(404, "MR404", "등록되지 않은 관심 지역입니다."),


    INTERNAL_SERVER_ERROR(500, "C500", "서버 내부 오류입니다."),
    RANDOM_CODE_GENERATION_FAILED(500, "C501", "랜덤 코드 생성에 실패했습니다."),

    ;

    private final int httpStatus;
    private final String code;
    private final String message;

}
