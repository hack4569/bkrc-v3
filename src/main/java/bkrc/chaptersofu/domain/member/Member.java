package bkrc.chaptersofu.domain.member;

import bkrc.chaptersofu.domain.common.shared.BaseEntity;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotEmpty;
import lombok.*;

import java.time.LocalDateTime;


@Schema(description = "회원 엔티티")
@Entity
@Table(name="MEMBER")
@Getter
@NoArgsConstructor
public class Member extends BaseEntity {
    // DB AUTO_INCREMENT(IDENTITY)로 채번한다. 저장(persist) 전에는 null 이므로, ID 가 필요하면 저장 결과에서 꺼내야 한다.
    @Schema(description = "회원 고유 ID (AUTO_INCREMENT)")
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long memberId;

    @Schema(description = "로그인 ID (유일값)", example = "user123")
    @NotEmpty
    @Column(unique = true)
    private String loginId;

    @Schema(description = "암호화된 비밀번호")
    @NotEmpty
    private String password;

    // 가입 환영 메일 등 알림 발송 대상 주소. 회원 간 중복을 막기 위해 unique 로 둔다.
    // 주의: 가입 시 선택 입력이고, 이 컬럼 추가 전에 가입한 기존 회원도 값이 없으므로 nullable 이다(MySQL unique 는 NULL 중복을 허용).
    //       값이 없는 회원은 메일 발송을 건너뛰어야 한다.
    @Schema(description = "이메일 (소문자로 정규화되어 저장)", example = "user@example.com")
    @Column(unique = true, length = 100)
    private String email;

//    @JsonIgnore
//    @Schema(description = "회원이 좋아요한 도서 목록")
//    @OneToMany(mappedBy = "member", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
//    private List<Like> myLikes;
//
//    @JsonIgnore
//    @Schema(description = "회원이 추천한 도서 목록")
//    @OneToMany(mappedBy = "member", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
//    private List<BookRecommendation> myBookRecommendations;

    @Schema(description = "회원 유형", example = "NORMAL")
    private String memberType;

    @Schema(description = "세션 ID")
    private String sessionId;

    @Schema(description = "도서 조회 유형 (bestseller 등)", example = "bestseller")
    @Column(length = 20)
    private String queryType;

    @Schema(description = "도서 필터 유형", example = "IT")
    @Column(length = 20)
    private String fiterType;

//    public Boolean checkPassword(String reqPssword, PasswordEncoder passwordEncoder) {
//        if (passwordEncoder.hashPassword(reqPssword).equals(this.password)) {
//            return true;
//        } else {
//            return false;
//        }
//    }
    public static Member register(String loginId, String email, String password, PasswordEncoder passwordEncoder) {
        Member member = new Member();
        member.loginId = loginId;
        // 저장 시점에 정규화해야 "User@Ex.com"과 "user@ex.com"이 별개 회원으로 들어가는 것을 DB unique 제약이 막을 수 있다.
        member.email = normalizeEmail(email);
        member.password = passwordEncoder.hashPassword(password);
        return member;
    }

    /**
     * 이메일 비교·저장 기준 형식(앞뒤 공백 제거 + 소문자)으로 바꾼다.
     * 중복 확인 쿼리와 저장이 같은 규칙을 써야 하므로 서비스도 이 메서드를 사용한다.
     * 주의: 로컬 파트(@ 앞)의 대소문자를 구분하는 메일 서버도 표준상 존재하지만, 실사용 서비스 대부분이 구분하지 않으므로 소문자로 통일한다.
     */
    public static String normalizeEmail(String email) {
        if (email == null || email.isBlank()) {
            // 이메일은 선택값이다. 빈 문자열을 그대로 저장하면 unique 제약 때문에 "이메일 없이 가입한" 두 번째 회원부터
            // 중복 오류가 나므로, 값이 없으면 항상 null 로 통일한다(NULL 은 unique 중복으로 보지 않는다).
            return null;
        }
        return email.trim().toLowerCase(java.util.Locale.ROOT);
    }

    public void modify(String password, PasswordEncoder passwordEncoder) {
        this.password = passwordEncoder.hashPassword(password);
    }

    public static Member registerForModify(String loginId, String password, PasswordEncoder passwordEncoder) {
        Member member = new Member();
        member.loginId = loginId;
        member.password = passwordEncoder.hashPassword(password);
        member.setUpdated(LocalDateTime.now());
        return member;
    }


    public boolean checkPassword(String passwordReq, PasswordEncoder passwordEncoder) {
        return passwordEncoder.checkPassword(passwordReq, this.password);
    }
}
