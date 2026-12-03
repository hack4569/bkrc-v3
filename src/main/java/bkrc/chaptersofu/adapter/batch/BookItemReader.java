package bkrc.chaptersofu.adapter.batch;

import bkrc.chaptersofu.application.bkrc.provided.BkrcFinder;
import bkrc.chaptersofu.application.bkrc.provided.BkrcRequest;
import bkrc.chaptersofu.domain.book.Book;
import bkrc.chaptersofu.domain.book.BookConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.item.*;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;

import java.util.*;

/**
 * 알라딘 베스트셀러를 페이지 단위로 읽어 오는 Reader.
 *
 * <p>page, buffer, seenExternalBookSet 처럼 실행 중에 바뀌는 상태를 가지므로 @StepScope 로 선언한다.
 * 싱글톤이면 앱을 재시작하지 않는 한 이전 실행의 page 값과 중복 확인 Set 이 다음 날 실행에 그대로 남아,
 * 1페이지부터 읽지 못하거나 첫 페이지부터 중복으로 판단되어 0건으로 COMPLETED 되는 문제가 생긴다.
 * 주의: Step 실행 중에만 실제 인스턴스가 생성되는 프록시 빈이므로, 단위 테스트에서는 new 로 직접 생성해야 한다.
 */
@Slf4j
@RequiredArgsConstructor
@Component
@StepScope
public class BookItemReader implements ItemReader<Book> {
    private final BkrcFinder bkrcFinder;
    private int page = 1;
    private Queue<Book> buffer = new LinkedList<>();
    private Set<String> seenExternalBookSet = new HashSet<>();

    @Override
    public Book read() {
        while (buffer.isEmpty()) {
            List<Book> bookItemList = bkrcFinder.getBestSeller(
                    BkrcRequest.builder()
                            .maxResults(BookConstants.ITEM_LIST_PAGE)
                            .start(page).build()
            );

            if (CollectionUtils.isEmpty(bookItemList)) return null;

            // 이번 페이지 isbn이 전부 이미 본 것이면 → 중복 페이지 → 종료
            boolean allDuplicated = bookItemList.stream()
                    .map(this::externalBookKey)
                    .anyMatch(seenExternalBookSet::contains);

            if (allDuplicated) return null;

            // 새로운 isbn만 등록하고 buffer에 추가
            bookItemList.stream()
                    .filter(book -> seenExternalBookSet.add(externalBookKey(book))) // add()가 false면 중복
                    .forEach(buffer::add);

            page++;
        }

        return buffer.poll();
    }

    private String externalBookKey(Book book) {
        // 판매처와 itemId를 함께 사용해 서로 다른 판매처의 동일 숫자 ID를 별개 도서로 처리한다.
        return book.getMallName() + ":" + book.getItemId();
    }

}
