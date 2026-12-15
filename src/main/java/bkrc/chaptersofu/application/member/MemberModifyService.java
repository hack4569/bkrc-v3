package bkrc.chaptersofu.application.member;

import bkrc.chaptersofu.application.messaging.RabbitMQConfig;

import bkrc.chaptersofu.application.required.event.EventType;
import bkrc.chaptersofu.application.required.event.payload.MemberJoinEventPayload;
import bkrc.chaptersofu.application.required.event.payload.MemberModifyEventPayload;
import bkrc.chaptersofu.application.required.event.payload.MemberWithdrawEventPayload;
import bkrc.chaptersofu.application.required.outbox.Outbox;
import bkrc.chaptersofu.application.required.outbox.OutboxEventRecorder;
import bkrc.chaptersofu.application.support.AfterCommitExecutor;
import bkrc.chaptersofu.domain.common.shared.ErrorCode;
import bkrc.chaptersofu.domain.common.shared.Snowflake;
import bkrc.chaptersofu.domain.member.MemberNotFoundException;
import bkrc.chaptersofu.application.member.provided.MemberRegister;
import bkrc.chaptersofu.application.member.provided.MemberModifyRequest;
import bkrc.chaptersofu.application.member.provided.MemberRegisterRequest;
import bkrc.chaptersofu.application.member.provided.MemberWithdrawRequest;
import bkrc.chaptersofu.domain.member.DuplicateMemberException;
import bkrc.chaptersofu.domain.member.Member;
import bkrc.chaptersofu.domain.member.PasswordEncoder;
import bkrc.chaptersofu.domain.member.PasswordNotEquals;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.time.LocalDateTime;

@Service
@Transactional
@Validated
@RequiredArgsConstructor
@Slf4j
public class MemberModifyService implements MemberRegister {
    private final MemberRepository memberRepository;
    private final Snowflake snowflake;
    private final PasswordEncoder passwordEncoder;
    private final OutboxEventRecorder eventRecorder;

    @Override
    public Member saveMember(MemberRegisterRequest request) {
        checkDuplicateId(request);
        checkDuplicateEmail(request);
        checkPwd(request.password(), request.passwordCheck());

        var member = Member.register(snowflake.nextId(), request.loginId(), request.email(), request.password(), passwordEncoder);
        var savedMember = memberRepository.save(member);
        // 이메일은 메일 컨슈머가 수신자로 사용하므로 이벤트에 함께 싣는다. 컨슈머가 회원을 다시 조회하지 않아도 되고,
        // 발송 시점에 회원이 이미 탈퇴했더라도 가입 당시 주소로 처리할 수 있다.
        // memberId 는 기존에 누락되어 항상 null 이었으므로 함께 채운다(중복 발송 방지 키 등으로 쓰기 위함).
        Outbox outbox = eventRecorder.record(EventType.MEMBER_JOIN,
                RabbitMQConfig.NOTIFICATION_DIRECT_EXCHANGE, RabbitMQConfig.JOIN_ROUTING_KEY,
                MemberJoinEventPayload.builder()
                        .memberId(savedMember.getMemberId())
                        .loginId(savedMember.getLoginId())
                        .email(savedMember.getEmail())
                        .created(savedMember.getCreated())
                        .build());
        // 회원과 Outbox가 모두 저장된 경우에만 가입 성공으로 기록합니다.
        AfterCommitExecutor.execute(() -> log.info(
                "MEMBER_REGISTERED memberId={} loginId={} outboxId={}",
                savedMember.getMemberId(), savedMember.getLoginId(), outbox.getOutboxId()
        ));
        return savedMember;
    }

    @Override
    public Member modifyMember(Long memberId, MemberModifyRequest request) {
        var member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MemberNotFoundException(memberId));
        if (!member.checkPassword(request.originPassword(), passwordEncoder)) {
            throw new PasswordNotEquals(ErrorCode.USER_NOT_EQUALS_PW);
        }
        this.checkPwd(request.newPassword(), request.newPasswordCheck());
        member.modify(request.newPassword(), passwordEncoder);
        var modifiedMember = memberRepository.save(member);
        // 회원정보 변경 알림 메일용 이벤트. 가입과 같이 회원 저장과 같은 트랜잭션에서 Outbox 에 기록해
        // "수정은 됐는데 알림 이벤트는 유실"되는 상황을 막는다. 비밀번호 등 변경 내용 자체는 이벤트에 싣지 않는다.
        Outbox outbox = eventRecorder.record(EventType.MEMBER_MODIFY,
                RabbitMQConfig.NOTIFICATION_DIRECT_EXCHANGE, RabbitMQConfig.MODIFY_ROUTING_KEY,
                MemberModifyEventPayload.builder()
                        .memberId(modifiedMember.getMemberId())
                        .loginId(modifiedMember.getLoginId())
                        .email(modifiedMember.getEmail())
                        .updated(modifiedMember.getUpdated())
                        .build());
        // 비밀번호 자체는 기록하지 않고 변경된 회원 식별자만 남깁니다.
        AfterCommitExecutor.execute(() -> log.info("MEMBER_MODIFIED memberId={} outboxId={}", memberId, outbox.getOutboxId()));
        return modifiedMember;
    }

    @Override
    public void withdrawMember(Long memberId, MemberWithdrawRequest request) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MemberNotFoundException(memberId));

        if (!member.checkPassword(request.password(), passwordEncoder)) {
            throw new PasswordNotEquals(ErrorCode.USER_NOT_EQUALS_PW);
        }
        //historyRepository.deleteByMemberId(memberId);
        memberRepository.deleteById(memberId);
        // 탈퇴 완료 알림 메일용 이벤트. 회원 행이 삭제되므로 컨슈머가 나중에 조회할 수 없다.
        // 그래서 수신 이메일·loginId 를 삭제 전에 읽어 둔 member 에서 꺼내 이벤트에 싣는다.
        // 삭제와 같은 트랜잭션에서 Outbox 에 기록하므로, 삭제가 롤백되면 탈퇴 메일 이벤트도 함께 사라진다.
        Outbox outbox = eventRecorder.record(EventType.MEMBER_WITHDRAW,
                RabbitMQConfig.NOTIFICATION_DIRECT_EXCHANGE, RabbitMQConfig.WITHDRAW_ROUTING_KEY,
                MemberWithdrawEventPayload.builder()
                        .memberId(memberId)
                        .loginId(member.getLoginId())
                        .email(member.getEmail())
                        .withdrawnAt(LocalDateTime.now())
                        .build());
        // 삭제 트랜잭션이 커밋된 이후에만 탈퇴 완료 로그를 남깁니다.
        AfterCommitExecutor.execute(() -> log.info("MEMBER_WITHDRAWN memberId={} outboxId={}", memberId, outbox.getOutboxId()));
    }

    private void checkPwd(String pwd, String pwdChk) {
        if (!pwd.equals(pwdChk)) {
            throw new PasswordNotEquals(ErrorCode.USER_NOT_EQUALS_PW);
        }
    }

    // 주의: 조회 후 저장 사이에 같은 이메일로 동시에 가입하면 둘 다 통과할 수 있다.
    //       그 경우 DB unique 제약이 최종적으로 막지만 DataIntegrityViolationException(500)으로 응답된다(로그인 ID 중복 확인과 같은 한계).
    private void checkDuplicateEmail(MemberRegisterRequest request) {
        String email = Member.normalizeEmail(request.email());
        // 이메일은 선택값이므로 입력하지 않았으면 중복 확인 대상이 아니다.
        if (email == null) {
            return;
        }
        if (memberRepository.existsByEmail(email)) {
            throw new DuplicateMemberException(ErrorCode.EMAIL_ALREADY_EXISTS);
        }
    }

    private void checkDuplicateId(MemberRegisterRequest request) {
        if (memberRepository.findMemberByLoginId(request.loginId()).isPresent()) {
            throw new DuplicateMemberException(ErrorCode.USER_ALREADY_EXISTS);
        }
    }
}
