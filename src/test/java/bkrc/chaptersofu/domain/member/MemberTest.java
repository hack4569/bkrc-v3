package bkrc.chaptersofu.domain.member;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class MemberTest {
    private final PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);

    @Test
    void 회원을_등록할_때_비밀번호를_해시한다() {
        when(passwordEncoder.hashPassword("password")).thenReturn("hashed");

        Member member = Member.register("member", "member@test.com", "password", passwordEncoder);

        // 회원 ID 는 DB AUTO_INCREMENT 로 저장 시점에 채번되므로, 저장 전에는 비어 있어야 한다.
        assertThat(member.getMemberId()).isNull();
        assertThat(member.getLoginId()).isEqualTo("member");
        assertThat(member.getPassword()).isEqualTo("hashed");
    }

    @Test
    void 비밀번호를_수정할_때_새_비밀번호를_해시한다() {
        when(passwordEncoder.hashPassword("old")).thenReturn("old-hash");
        when(passwordEncoder.hashPassword("new")).thenReturn("new-hash");
        Member member = Member.register("member", "member@test.com", "old", passwordEncoder);

        member.modify("new", passwordEncoder);

        assertThat(member.getPassword()).isEqualTo("new-hash");
    }

    @Test
    void 입력한_비밀번호가_저장된_해시와_일치하는지_확인한다() {
        when(passwordEncoder.hashPassword("password")).thenReturn("hashed");
        when(passwordEncoder.checkPassword("password", "hashed")).thenReturn(true);
        Member member = Member.register("member", "member@test.com", "password", passwordEncoder);

        assertThat(member.checkPassword("password", passwordEncoder)).isTrue();
    }

    @Test
    void 회원을_등록할_때_이메일을_소문자로_정규화하고_앞뒤_공백을_제거한다() {
        // 대소문자만 다른 이메일이 별개 회원으로 저장되면 DB unique 제약이 중복을 막지 못한다.
        Member member = Member.register("member", "  User@Example.COM ", "password", passwordEncoder);

        assertThat(member.getEmail()).isEqualTo("user@example.com");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"", "   "})
    void 빈_이메일은_null로_정규화한다(String email) {
        // 이메일은 선택값이다. 빈 문자열이 저장되면 unique 제약 때문에 이메일 없이 가입한 두 번째 회원부터 중복 오류가 난다.
        assertThat(Member.normalizeEmail(email)).isNull();
    }

    @Test
    void 이메일이_null이면_정규화_결과도_null이다() {
        // 이메일 컬럼 추가 전 가입한 회원 데이터와 같은 상태를 다룰 수 있어야 한다.
        assertThat(Member.normalizeEmail(null)).isNull();
    }
}
