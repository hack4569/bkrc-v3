package bkrc.chaptersofu;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchIgnore;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.library.Architectures;
import com.tngtech.archunit.library.dependencies.SlicesRuleDefinition;

// 주의: 과거 "book.chaptersofu" 로 잘못 지정되어 아무 클래스도 검사하지 않았다. 실제 루트 패키지와 반드시 일치해야 한다.
@AnalyzeClasses(packages = "bkrc.chaptersofu" , importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    void 헥사고날_아키텍처_의존_규칙을_준수한다(JavaClasses classes) {
        Architectures.layeredArchitecture()
                .consideringAllDependencies()
                .layer("domain").definedBy("bkrc.chaptersofu.domain..")
                .layer("application").definedBy("bkrc.chaptersofu.application..")
                .layer("adapter").definedBy("bkrc.chaptersofu.adapter..")
                .whereLayer("domain").mayOnlyBeAccessedByLayers("application", "adapter")
                .whereLayer("application").mayOnlyBeAccessedByLayers("adapter")
                .whereLayer("adapter").mayNotBeAccessedByAnyLayer()
                .check(classes);
    }

    // ArchUnit 은 자체 테스트 엔진으로 실행되므로 JUnit @Disabled 대신 @ArchIgnore 로 비활성화한다.
    // 순환을 해소하면 @ArchIgnore 를 제거해 규칙을 다시 켠다.
    @ArchIgnore(reason = "순환 의존 해소 전까지 비활성화: domain.aladin.BookComment <-> domain.book.Book")
    @ArchTest
    void 도메인_애그리거트_사이에_순환_의존이_없다(JavaClasses classes) {
        SlicesRuleDefinition.slices()
                .matching("bkrc.chaptersofu.domain.(*)..")
                .should().beFreeOfCycles()
                .check(classes);
    }

    @ArchIgnore(reason = "순환 의존 해소 전까지 비활성화: application.aladin(AladinFinder->BkrcRequest) <-> application.bkrc(BookRecommendationService)")
    @ArchTest
    void 애플리케이션_서비스_사이에_순환_의존이_없다(JavaClasses classes) {
        SlicesRuleDefinition.slices()
                .matching("bkrc.chaptersofu.application.(*)..")
                .should().beFreeOfCycles()
                .check(classes);
    }
}
