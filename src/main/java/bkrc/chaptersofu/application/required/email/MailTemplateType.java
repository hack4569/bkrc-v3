package bkrc.chaptersofu.application.required.email;

/**
 * 메일 종류(템플릿) 식별자.
 *
 * <p>핸들러는 "어떤 종류의 메일을 어떤 값으로 보낼지"만 정하고, 실제 제목·본문 문구는 adapter 의 MailTemplate 이 만든다.
 * 문구를 바꿀 때 핸들러를 고치지 않아도 되게 하려는 분리다.
 */
public enum MailTemplateType {

    /** 회원가입 축하 메일. 필요한 변수: {@link #LOGIN_ID} */
    MEMBER_JOIN,

    /** 회원정보(비밀번호) 변경 알림 메일. 본인이 바꾸지 않은 변경을 알아챌 수 있게 하는 보안 알림 성격이다. 필요한 변수: {@link #LOGIN_ID} */
    MEMBER_MODIFY,

    /** 회원 탈퇴 완료 메일. 필요한 변수: {@link #LOGIN_ID} */
    MEMBER_WITHDRAW;

    /**
     * 템플릿 변수 키: 로그인 ID. 원래 값을 넘기면 템플릿이 가려서(예: user123 → u*****3) 출력한다.
     * 주의: 핸들러와 템플릿이 같은 키를 써야 하므로 문자열을 직접 쓰지 말고 이 상수를 사용한다.
     */
    public static final String LOGIN_ID = "loginId";
}
