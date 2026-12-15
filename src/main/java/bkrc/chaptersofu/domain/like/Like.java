package bkrc.chaptersofu.domain.like;

import bkrc.chaptersofu.domain.book.Book;
import bkrc.chaptersofu.domain.common.shared.BaseEntity;
import bkrc.chaptersofu.domain.member.Member;
import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;

@Schema(description = "도서 좋아요 엔티티")
@Entity
@Table(name = "like_book", uniqueConstraints =
        @UniqueConstraint(name = "uk_like_book_member", columnNames = {"book_id", "member_id"}))
@Getter
public class Like extends BaseEntity {
    // DB AUTO_INCREMENT(IDENTITY)로 채번한다. 저장(persist) 전에는 null 이므로, ID 가 필요하면 저장 결과에서 꺼내야 한다.
    @Schema(description = "좋아요 ID (AUTO_INCREMENT)")
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long likeId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id")
    @JsonIgnore
    private Member member;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "book_id", nullable = false)
    @JsonIgnore
    private Book book;

    protected Like() {
    }

    public static Like create(Book book, Member member) {
        Like like = new Like();
        like.book = book;
        like.member = member;
        return like;
    }
}
