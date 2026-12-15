package bkrc.chaptersofu.domain.common.shared;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@AllArgsConstructor
public enum ErrorCode {
    ALADIN_NOT_READY(HttpStatus.SERVICE_UNAVAILABLE, "EAL1", "준비중입니다."),
    ALADIN_CLIENT_ERROR(HttpStatus.SERVICE_UNAVAILABLE, "EAL2", "알라딘 API 에러"),
    ALADIN_NOT_FOUND(HttpStatus.NOT_FOUND, "EAL3","책 정보를 찾을 수 없습니다."),
    BOOK_NOT_FOUND(HttpStatus.NOT_FOUND, "EAL4", "조회되지 않는 상품번호입니다."),

    USER_NOT_EQUALS_PW(HttpStatus.BAD_REQUEST, "EU1", "비밀번호가 일치하지 않습니다."),
    USER_ALREADY_EXISTS(HttpStatus.CONFLICT, "EU2", "이미 등록된 사용자 입니다."),
    USER_NOT_FOUND(HttpStatus.NOT_FOUND, "EU3","해당 아이디를 찾을 수 없습니다."),
    // 로그인 ID 중복(EU2)과 구분해야 클라이언트가 어느 입력란을 고치라고 안내할 수 있다.
    EMAIL_ALREADY_EXISTS(HttpStatus.CONFLICT, "EU4", "이미 사용 중인 이메일입니다."),

    LIKE_ALREADY_EXISTS(HttpStatus.CONFLICT, "EL1","이미 처리 되었습니다."),

    HISTORY_ALREADY_EXISTS(HttpStatus.CONFLICT, "EH1","이미 등록되었습니다."),

    RECOMMENDATION_NOT_EDITABLE(HttpStatus.CONFLICT, "ER1", "미승인 상태의 추천만 수정할 수 있습니다."),

    COUPON_NOT_FOUND(HttpStatus.NOT_FOUND, "EC1", "쿠폰을 찾을 수 없습니다."),
    COUPON_NOT_DOWNLOADABLE(HttpStatus.CONFLICT, "EC2",
            "쿠폰이 비활성 상태이거나 다운로드 가능 기간 또는 유효기간이 아닙니다."),
    COUPON_ALREADY_ISSUED(HttpStatus.CONFLICT, "EC3", "이미 다운로드한 쿠폰입니다."),
    MEMBER_COUPON_NOT_FOUND(HttpStatus.NOT_FOUND, "EC4", "보유 쿠폰을 찾을 수 없습니다."),
    COUPON_ALREADY_USED(HttpStatus.CONFLICT, "EC5", "이미 사용한 쿠폰입니다."),
    COUPON_NOT_VALID(HttpStatus.CONFLICT, "EC6", "쿠폰 유효기간이 아닙니다."),
    COUPON_OUT_OF_STOCK(HttpStatus.CONFLICT, "EC7", "쿠폰 재고가 모두 소진되어 더 이상 다운로드할 수 없습니다."),
    // EC8, EC9 는 대기열 기능 제거로 삭제됐다. 클라이언트 혼동을 막기 위해 코드 번호를 재사용하지 않는다.
    // 쿠폰 오픈 시각(startsAt) 이전에 다운로드를 시도한 경우. 리소스는 존재하지만 현재 상태와 충돌하므로 409를 사용한다.
    // EC2(비활성/기간 아님)와 분리해 클라이언트가 "오픈 전" 안내(카운트다운 등)로 분기할 수 있게 한다.
    COUPON_NOT_STARTED(HttpStatus.CONFLICT, "EC10", "아직 쿠폰 다운로드 시작 시각이 아닙니다."),

    AUTHENTICATION_FAILED(HttpStatus.UNAUTHORIZED, "EAU1","인증에 실패했습니다."),
    SERVER_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "ECM0", "에러가 발생하였습니다."),
    INVALID_TIME(HttpStatus.INTERNAL_SERVER_ERROR, "ECM1", "Invalid Time"),
    EVENT_HANDLER_NOT_FOUND(HttpStatus.INTERNAL_SERVER_ERROR,"ECM2", "이벤트 핸들러를 찾을 수 없습니다.");

    private final HttpStatus status;
    private final String code;
    private final String message;
}
