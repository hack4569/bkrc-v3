package bkrc.chaptersofu.application.member;


import bkrc.chaptersofu.domain.member.Member;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface MemberRepository extends JpaRepository<Member, Long> {
    Optional<Member> findMemberByLoginId(String loginId);

    // 가입 시 이메일 중복 확인용. 호출 전에 Member.normalizeEmail 로 정규화한 값을 넘겨야 저장 형식과 일치한다.
    boolean existsByEmail(String email);
}
