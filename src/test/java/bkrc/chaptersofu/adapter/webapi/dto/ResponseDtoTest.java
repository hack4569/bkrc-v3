package bkrc.chaptersofu.adapter.webapi.dto;

import bkrc.chaptersofu.adapter.client.aladin.dto.RecommendView;
import bkrc.chaptersofu.domain.aladin.BookComment;
import bkrc.chaptersofu.domain.book.Book;
import bkrc.chaptersofu.domain.book.BookFixture;
import bkrc.chaptersofu.domain.coupon.Coupon;
import bkrc.chaptersofu.domain.coupon.Issuance;
import bkrc.chaptersofu.domain.coupon.IssuanceStatus;
import bkrc.chaptersofu.domain.like.Like;
import bkrc.chaptersofu.domain.recommendation.BookRecommendation;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 엔티티를 API 응답으로 변환할 때 필드가 누락되거나 뒤바뀌지 않는지 검증한다.
 */
class ResponseDtoTest {
    private final Book book = BookFixture.book(1L, "데미안", "헤세", "국내도서>소설", "2020-01-01");

    @Test
    void 도서_응답은_엔티티_필드를_그대로_복사한다() {
        BookResponse response = BookResponse.from(book);
        BookSearchResponse search = BookSearchResponse.from(book);

        assertThat(response.bookId()).isEqualTo(1L);
        assertThat(response.title()).isEqualTo("데미안");
        assertThat(response.mallName()).isEqualTo(book.getMallName());
        assertThat(response.categoryName()).isEqualTo("국내도서>소설");
        assertThat(search).isEqualTo(new BookSearchResponse(1L, book.getItemId(), book.getMallName(),
                "데미안", "헤세", book.getCover(), book.getLink()));
    }

    @Test
    void 추천_뷰는_저자와_카테고리를_축약하고_코멘트를_정해진_순서로_정렬한다() {
        BookComment toc = comment(1L, "toc");
        BookComment user = comment(2L, "user");
        BookComment phraseLater = comment(5L, "phrase");
        BookComment phraseEarlier = comment(3L, "phrase");
        BookComment unknown = comment(4L, "unknown");
        Book target = BookFixture.book(1L, "데미안", "헤세,옮긴이,감수", "국내도서>소설>독일", "2020-01-01",
                null, null, null, null, List.of(toc, user, phraseLater, phraseEarlier, unknown));

        RecommendView view = RecommendView.from(target);

        assertThat(view.getAuthor()).isEqualTo("헤세 외 2명");
        assertThat(view.getCategoryName()).isEqualTo("소설");
        // 정의되지 않은 타입은 마지막에 두고, 같은 타입은 ID 순으로 정렬해야 화면 순서가 안정적이다.
        assertThat(view.getRecommendCommentList())
                .containsExactly(user, phraseEarlier, phraseLater, toc, unknown);
    }

    @Test
    void 추천_뷰는_구분자가_없으면_원본_값을_사용한다() {
        RecommendView view = RecommendView.from(BookFixture.book(1L, "제목", "헤세", "소설", "2020-01-01"));

        assertThat(view.getAuthor()).isEqualTo("헤세");
        assertThat(view.getCategoryName()).isEqualTo("소설");
        assertThat(view.getRecommendCommentList()).isEmpty();
    }

    // MemberCoupon 제거 후 쿠폰 응답은 Coupon(총/발급 수량)과 Issuance(발급 내역) 기준으로 만든다.
    @Test
    void 쿠폰_응답은_총수량에서_발급수량을_뺀_남은_수량을_내려준다() {
        LocalDateTime now = LocalDateTime.of(2026, 11, 28, 12, 0);
        Coupon coupon = new Coupon("쿠폰", 10, 3, 7, now, now, 1L);

        CouponResponse response = CouponResponse.from(coupon);

        assertThat(response).isEqualTo(new CouponResponse(1L, "쿠폰", 10, 7, 7, now));
    }

    @Test
    void 쿠폰_응답의_남은_수량은_음수가_되지_않는다() {
        // Redis 선차감과 DB 반영 시차로 issuedQuantity 가 totalQuantity 를 넘는 순간이 있어도 음수를 노출하면 안 된다.
        Coupon coupon = new Coupon("쿠폰", 10, 12, 7, null, LocalDateTime.of(2026, 11, 28, 12, 0), 1L);

        assertThat(CouponResponse.from(coupon).remainingQuantity()).isZero();
    }

    @Test
    void 보유_쿠폰_응답은_발급_내역과_쿠폰_이름을_합친다() {
        LocalDateTime issuedAt = LocalDateTime.of(2026, 11, 28, 12, 0);
        Coupon coupon = new Coupon("쿠폰", 10, 1, 7, issuedAt, issuedAt, 1L);
        Issuance issuance = new Issuance(10L, 1L, IssuanceStatus.ISSUED, issuedAt, issuedAt.plusDays(7), null, 100L);

        CouponResponse.Issued issued = CouponResponse.Issued.from(issuance, coupon);

        // 만료 시각은 응답에서 다시 계산하지 않고 Issuance 에 저장된 값을 그대로 내려야 사용 검증과 일치한다.
        assertThat(issued).isEqualTo(new CouponResponse.Issued(100L, 1L, "쿠폰", IssuanceStatus.ISSUED,
                issuedAt, issuedAt.plusDays(7), null));
    }

    @Test
    void 좋아요와_추천_응답은_연관_도서_정보를_포함한다() {
        Like saved = Like.create(book, null);
        // 좋아요 ID 는 DB AUTO_INCREMENT 로 채번되므로, 저장 후 상태를 흉내 내기 위해 직접 지정한다.
        ReflectionTestUtils.setField(saved, "likeId", 9L);
        MyLikeResponse like = MyLikeResponse.of(saved);
        MyRecommendationResponse recommendation = MyRecommendationResponse.from(
                BookRecommendation.create(1L, "cover", "데미안", "link", "추천합니다", null));

        assertThat(like).isEqualTo(new MyLikeResponse(9L, 1L, book.getItemId(), "데미안", book.getCover(),
                "헤세", book.getPublisher(), book.getLink()));
        // 신규 추천은 관리자 검토 전이므로 승인 대기(W) 상태로 응답해야 한다.
        assertThat(recommendation).isEqualTo(
                new MyRecommendationResponse(1L, "cover", "데미안", "link", "W", "추천합니다"));
    }

    private BookComment comment(Long id, String type) {
        BookComment comment = BookComment.create("내용" + id, type);
        comment.setBookCommentId(id);
        return comment;
    }
}
