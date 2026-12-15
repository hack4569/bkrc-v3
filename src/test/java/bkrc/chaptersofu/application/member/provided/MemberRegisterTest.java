package bkrc.chaptersofu.application.member.provided;

import bkrc.chaptersofu.application.member.provided.*;

import bkrc.chaptersofu.adapter.webapi.CommonApiTest;
import bkrc.chaptersofu.application.required.event.Event;
import bkrc.chaptersofu.application.required.event.EventType;
import bkrc.chaptersofu.application.required.event.payload.MemberModifyEventPayload;
import bkrc.chaptersofu.application.required.event.payload.MemberWithdrawEventPayload;
import bkrc.chaptersofu.application.required.outbox.Outbox;
import bkrc.chaptersofu.application.required.outbox.OutboxRepository;
import bkrc.chaptersofu.domain.common.shared.ErrorCode;
import bkrc.chaptersofu.application.member.provided.MemberModifyRequest;
import bkrc.chaptersofu.application.member.provided.MemberRegisterRequest;
import bkrc.chaptersofu.application.member.provided.MemberWithdrawRequest;
import bkrc.chaptersofu.domain.member.DuplicateMemberException;
import bkrc.chaptersofu.domain.member.Member;
import bkrc.chaptersofu.domain.member.MemberNotFoundException;
import bkrc.chaptersofu.domain.member.PasswordEncoder;
import bkrc.chaptersofu.domain.member.PasswordNotEquals;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.*;

/**
 * MemberRegister 포트(가입·수정·탈퇴) 통합 테스트.
 *
 * <p>검증: 가입·수정·탈퇴의 DB 반영, 수정·탈퇴 시 알림 메일용 Outbox(MEMBER_MODIFY / MEMBER_WITHDRAW)가
 * 같은 트랜잭션에서 1건 기록되는지와 payload 내용(memberId·loginId·email, 비밀번호 비포함), 비밀번호 불일치 시 미기록.
 * <p>범위 밖: Outbox 발행(RabbitMQ 는 TestConfig 에서 mock), 컨슈머·메일 발송(핸들러 단위 테스트 담당),
 * 롤백 시 Outbox 동반 롤백(OutboxEventRecorderTest 담당).
 *
 * <p>주의: 가입 시에도 MEMBER_JOIN Outbox 가 생기고 다른 테스트가 남긴 행이 있을 수 있으므로,
 * Outbox 는 전체 개수가 아니라 이벤트 타입별 증가분으로 센다.
 */
@CommonApiTest
@Transactional
class MemberRegisterTest {
    @Autowired
    private MemberFinder memberFinder;
    @Autowired
    private MemberRegister memberRegister;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private OutboxRepository outboxRepository;

    @Test
    void 회원을_등록한다() {
        Member newmMember = memberRegister.saveMember(new MemberRegisterRequest("testuser", "testuser@test.com", "password", "password"));
        assertNotNull(newmMember);
    }

    @Test
    void 로그인_ID가_중복되면_회원_등록에_실패한다() {
        memberRegister.saveMember(new MemberRegisterRequest("duplicateUser", "duplicateUser@test.com", "password", "password"));
        entityManager.flush();
        entityManager.clear();

        DuplicateMemberException exception = catchThrowableOfType(
                DuplicateMemberException.class,
                () -> memberRegister.saveMember(
                        new MemberRegisterRequest("duplicateUser", "duplicateUser@test.com", "password", "password"))
        );

        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.USER_ALREADY_EXISTS);
    }

    @Test
    void 이메일이_중복되면_회원_등록에_실패한다() {
        memberRegister.saveMember(new MemberRegisterRequest("emailOwner", "same@test.com", "password", "password"));
        entityManager.flush();
        entityManager.clear();

        // 로그인 ID 는 달라도 이메일이 같으면 막아야 하며, 클라이언트가 구분할 수 있도록 EU2 가 아닌 EU4 여야 한다.
        DuplicateMemberException exception = catchThrowableOfType(
                DuplicateMemberException.class,
                () -> memberRegister.saveMember(
                        new MemberRegisterRequest("otherUser", "same@test.com", "password", "password"))
        );

        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.EMAIL_ALREADY_EXISTS);
    }

    @Test
    void 대소문자만_다른_이메일도_중복으로_본다() {
        memberRegister.saveMember(new MemberRegisterRequest("caseOwner", "case@test.com", "password", "password"));
        entityManager.flush();
        entityManager.clear();

        DuplicateMemberException exception = catchThrowableOfType(
                DuplicateMemberException.class,
                () -> memberRegister.saveMember(
                        new MemberRegisterRequest("caseOther", " CASE@Test.com ", "password", "password"))
        );

        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.EMAIL_ALREADY_EXISTS);
    }

    @Test
    void 회원을_등록하면_정규화된_이메일이_저장된다() {
        Member member = memberRegister.saveMember(
                new MemberRegisterRequest("storedEmailUser", "Stored@Test.com", "password", "password"));
        entityManager.flush();
        entityManager.clear();

        assertThat(memberFinder.getMemberById(member.getMemberId()).getEmail()).isEqualTo("stored@test.com");
    }

    @Test
    void 이메일_없이도_회원을_등록할_수_있다() {
        Member member = memberRegister.saveMember(new MemberRegisterRequest("noEmailUser", null, "password", "password"));
        entityManager.flush();
        entityManager.clear();

        assertThat(memberFinder.getMemberById(member.getMemberId()).getEmail()).isNull();
    }

    @Test
    void 여러_회원이_이메일_없이_가입해도_중복으로_보지_않는다() {
        // 빈 값이 빈 문자열로 저장되면 unique 제약에 걸리므로, null·빈 값 모두 null 로 저장되어 여러 명이 가입할 수 있어야 한다.
        memberRegister.saveMember(new MemberRegisterRequest("noEmailFirst", null, "password", "password"));
        memberRegister.saveMember(new MemberRegisterRequest("noEmailSecond", "", "password", "password"));
        memberRegister.saveMember(new MemberRegisterRequest("noEmailThird", "  ", "password", "password"));

        assertThatCode(() -> entityManager.flush()).doesNotThrowAnyException();
    }

    @Test
    void 비밀번호가_일치하지_않으면_회원_등록에_실패한다() {
        PasswordNotEquals exception = catchThrowableOfType(
                PasswordNotEquals.class,
                () -> memberRegister.saveMember(
                        new MemberRegisterRequest("passwordMismatchUser", "passwordMismatchUser@test.com", "password", "differentPassword"))
        );

        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.USER_NOT_EQUALS_PW);
    }

    @Test
    void 회원_정보를_수정한다() {
        Member member = memberRegister.saveMember(new MemberRegisterRequest("testuser", "testuser@test.com", "password", "password"));
        entityManager.flush();
        entityManager.clear();

        var found = memberFinder.getMemberById(member.getMemberId());
        var modifiedMember = memberRegister.modifyMember(found.getMemberId(), new MemberModifyRequest("testuser", "password", "newpassword", "newpassword"));
        // 회원 기능은 Spring Security가 아닌 도메인의 비밀번호 검증 계약을 사용합니다.
        assertTrue(passwordEncoder.checkPassword("newpassword", modifiedMember.getPassword()));
    }

    @Test
    void 회원을_탈퇴한다() {
        Member member = memberRegister.saveMember(new MemberRegisterRequest("testuser", "testuser@test.com", "password", "password"));
        entityManager.flush();
        entityManager.clear();

        var found = memberFinder.getMemberById(member.getMemberId());
        memberRegister.withdrawMember(found.getMemberId(), new MemberWithdrawRequest("password"));
        entityManager.flush();
        entityManager.clear();

        assertThatThrownBy(() -> memberFinder.getMemberById(member.getMemberId()))
                .isInstanceOf(MemberNotFoundException.class);
    }

    @Test
    void 회원정보를_수정하면_MEMBER_MODIFY_Outbox가_한_건_기록된다() {
        Member member = 가입_후_영속성_컨텍스트_비우기("outbox_modify01", "outbox_modify01@test.com", "originPw1");
        int before = outboxes(EventType.MEMBER_MODIFY).size();

        memberRegister.modifyMember(member.getMemberId(),
                new MemberModifyRequest("outbox_modify01", "originPw1", "changedPw2", "changedPw2"));
        entityManager.flush();
        entityManager.clear();

        // 수정과 같은 트랜잭션에서 기록되어야 "수정은 됐는데 알림 이벤트는 유실"되는 상황이 생기지 않는다.
        assertThat(outboxes(EventType.MEMBER_MODIFY)).hasSize(before + 1);
    }

    @Test
    void 회원정보_수정_Outbox_payload에_회원_식별자와_이메일이_들어간다() {
        Member member = 가입_후_영속성_컨텍스트_비우기("outbox_modify02", "outbox_modify02@test.com", "originPw1");

        memberRegister.modifyMember(member.getMemberId(),
                new MemberModifyRequest("outbox_modify02", "originPw1", "changedPw2", "changedPw2"));
        entityManager.flush();
        entityManager.clear();

        // 컨슈머는 회원을 다시 조회하지 않고 payload 만으로 수신자·로그인 ID 를 정하므로 세 값이 모두 있어야 한다.
        MemberModifyEventPayload payload = (MemberModifyEventPayload) Event.fromJson(
                최근_Outbox(EventType.MEMBER_MODIFY).getPayload(), MemberModifyEventPayload.class).getPayload();
        assertThat(payload.getMemberId()).isEqualTo(member.getMemberId());
        assertThat(payload.getLoginId()).isEqualTo("outbox_modify02");
        assertThat(payload.getEmail()).isEqualTo("outbox_modify02@test.com");
    }

    @Test
    void 회원정보_수정_Outbox_payload에_비밀번호가_들어가지_않는다() {
        Member member = 가입_후_영속성_컨텍스트_비우기("outbox_modify03", "outbox_modify03@test.com", "originPw1");

        Member modified = memberRegister.modifyMember(member.getMemberId(),
                new MemberModifyRequest("outbox_modify03", "originPw1", "changedPw2", "changedPw2"));
        entityManager.flush();
        entityManager.clear();

        // Outbox payload 는 DB·메시지 큐·로그에 평문으로 남으므로 원래/새 비밀번호와 해시 모두 실리면 안 된다.
        String json = 최근_Outbox(EventType.MEMBER_MODIFY).getPayload();
        assertThat(json)
                .doesNotContain("originPw1")
                .doesNotContain("changedPw2")
                .doesNotContain(modified.getPassword())
                .doesNotContainIgnoringCase("password");
    }

    @Test
    void 기존_비밀번호가_틀려_수정에_실패하면_MEMBER_MODIFY_Outbox가_기록되지_않는다() {
        Member member = 가입_후_영속성_컨텍스트_비우기("outbox_modify04", "outbox_modify04@test.com", "originPw1");
        int before = outboxes(EventType.MEMBER_MODIFY).size();

        PasswordNotEquals exception = catchThrowableOfType(PasswordNotEquals.class,
                () -> memberRegister.modifyMember(member.getMemberId(),
                        new MemberModifyRequest("outbox_modify04", "wrongPw9", "changedPw2", "changedPw2")));

        // 수정되지 않았는데 "변경되었습니다" 메일이 나가면 사용자에게 잘못된 보안 경고를 주게 된다.
        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.USER_NOT_EQUALS_PW);
        assertThat(outboxes(EventType.MEMBER_MODIFY)).hasSize(before);
    }

    @Test
    void 새_비밀번호_확인이_달라_수정에_실패하면_MEMBER_MODIFY_Outbox가_기록되지_않는다() {
        Member member = 가입_후_영속성_컨텍스트_비우기("outbox_modify05", "outbox_modify05@test.com", "originPw1");
        int before = outboxes(EventType.MEMBER_MODIFY).size();

        PasswordNotEquals exception = catchThrowableOfType(PasswordNotEquals.class,
                () -> memberRegister.modifyMember(member.getMemberId(),
                        new MemberModifyRequest("outbox_modify05", "originPw1", "changedPw2", "differentPw3")));

        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.USER_NOT_EQUALS_PW);
        assertThat(outboxes(EventType.MEMBER_MODIFY)).hasSize(before);
    }

    @Test
    void 회원을_탈퇴하면_MEMBER_WITHDRAW_Outbox가_한_건_기록된다() {
        Member member = 가입_후_영속성_컨텍스트_비우기("outbox_withdraw01", "outbox_withdraw01@test.com", "originPw1");
        int before = outboxes(EventType.MEMBER_WITHDRAW).size();

        memberRegister.withdrawMember(member.getMemberId(), new MemberWithdrawRequest("originPw1"));
        entityManager.flush();
        entityManager.clear();

        assertThat(outboxes(EventType.MEMBER_WITHDRAW)).hasSize(before + 1);
    }

    @Test
    void 회원_행이_삭제돼도_탈퇴_Outbox_payload에_회원_식별자와_이메일이_남는다() {
        Member member = 가입_후_영속성_컨텍스트_비우기("outbox_withdraw02", "outbox_withdraw02@test.com", "originPw1");

        memberRegister.withdrawMember(member.getMemberId(), new MemberWithdrawRequest("originPw1"));
        entityManager.flush();
        entityManager.clear();

        // 탈퇴 후에는 컨슈머가 회원을 조회할 수 없으므로, 삭제 전에 읽은 값이 payload 에 실려 있어야 메일을 보낼 수 있다.
        assertThatThrownBy(() -> memberFinder.getMemberById(member.getMemberId()))
                .isInstanceOf(MemberNotFoundException.class);
        MemberWithdrawEventPayload payload = (MemberWithdrawEventPayload) Event.fromJson(
                최근_Outbox(EventType.MEMBER_WITHDRAW).getPayload(), MemberWithdrawEventPayload.class).getPayload();
        assertThat(payload.getMemberId()).isEqualTo(member.getMemberId());
        assertThat(payload.getLoginId()).isEqualTo("outbox_withdraw02");
        assertThat(payload.getEmail()).isEqualTo("outbox_withdraw02@test.com");
    }

    @Test
    void 비밀번호가_틀려_탈퇴에_실패하면_MEMBER_WITHDRAW_Outbox가_기록되지_않는다() {
        Member member = 가입_후_영속성_컨텍스트_비우기("outbox_withdraw03", "outbox_withdraw03@test.com", "originPw1");
        int before = outboxes(EventType.MEMBER_WITHDRAW).size();

        PasswordNotEquals exception = catchThrowableOfType(PasswordNotEquals.class,
                () -> memberRegister.withdrawMember(member.getMemberId(), new MemberWithdrawRequest("wrongPw9")));

        // 탈퇴되지 않은 회원에게 "탈퇴가 완료되었습니다" 메일이 나가면 안 된다.
        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.USER_NOT_EQUALS_PW);
        assertThat(outboxes(EventType.MEMBER_WITHDRAW)).hasSize(before);
    }

    // 가입 시 생기는 MEMBER_JOIN Outbox 와 섞이지 않도록 반드시 타입으로 걸러 센다.
    private List<Outbox> outboxes(EventType type) {
        return outboxRepository.findAll().stream()
                .filter(outbox -> outbox.getEventType() == type)
                .toList();
    }

    // IDENTITY 키라 가장 큰 outboxId 가 이 테스트에서 방금 기록한 행이다.
    private Outbox 최근_Outbox(EventType type) {
        return outboxes(type).stream()
                .max(java.util.Comparator.comparing(Outbox::getOutboxId))
                .orElseThrow();
    }

    // 수정·탈퇴가 1차 캐시가 아닌 DB 에서 회원을 읽도록 가입 직후 flush/clear 한다.
    // loginId 는 API 검증 규칙(영문·숫자·밑줄 4~20자)을 지킨다.
    private Member 가입_후_영속성_컨텍스트_비우기(String loginId, String email, String password) {
        Member member = memberRegister.saveMember(new MemberRegisterRequest(loginId, email, password, password));
        entityManager.flush();
        entityManager.clear();
        return member;
    }
}
