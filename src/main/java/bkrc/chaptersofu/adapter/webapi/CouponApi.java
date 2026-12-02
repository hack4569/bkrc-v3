package bkrc.chaptersofu.adapter.webapi;

import bkrc.chaptersofu.adapter.webapi.dto.CouponResponse;
import bkrc.chaptersofu.application.coupon.dto.IssuanceResponse;
import bkrc.chaptersofu.application.coupon.dto.CreateCouponRequest;
import bkrc.chaptersofu.application.coupon.provided.CouponFinder;
import bkrc.chaptersofu.application.coupon.provided.CouponRegister;
import bkrc.chaptersofu.domain.coupon.Coupon;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "쿠폰 (Coupon)", description = "선착순 쿠폰 다운로드 / 보유 쿠폰 API")
@RestController
@RequestMapping("/v1/coupons")
@RequiredArgsConstructor
public class CouponApi {
    private final CouponFinder couponFinder;
    private final CouponRegister couponRegister;

//    @GetMapping
//    public List<CouponResponse> coupons() {
//        return couponFinder.getDownloadable().stream()
//                .map(CouponResponse::from)
//                .toList();
//    }

    @Operation(
            summary = "쿠폰 다운로드(발급)",
            description = "선착순 쿠폰을 발급합니다. DB 저장은 Kafka 워커가 비동기로 하므로 응답의 id 는 null 입니다. JWT 인증이 필요합니다."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "발급 성공 (DB 저장은 비동기)"),
            // ErrorCode 의 실제 HTTP 상태와 맞춘다. ErrorCode 상태값을 바꾸면 이 문서도 함께 고쳐야 한다.
            @ApiResponse(responseCode = "404", description = "EC1: 쿠폰을 찾을 수 없음",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "409", description = "EC3 중복 발급 / EC7 매진 / 오픈 전 등 발급 불가",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    })
    @PostMapping("/{couponId}/download")
    public IssuanceResponse download(
            @Parameter(description = "쿠폰 ID", required = true, example = "1")
            @PathVariable Long couponId,
            @Parameter(hidden = true) @AuthenticationPrincipal Long memberId) {
        var issuance = couponRegister.download(couponId, memberId);
        return IssuanceResponse.from(issuance);
    }

    @PostMapping
    public ResponseEntity<CouponResponse> create(@RequestBody CreateCouponRequest request) {
        Coupon coupon = couponRegister.createCoupon(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(CouponResponse.from(coupon));
    }

    @Operation(summary = "보유 쿠폰 조회", description = "로그인한 회원이 발급받은 쿠폰 목록을 조회합니다. JWT 인증이 필요합니다.")
    @GetMapping("/my")
    public List<CouponResponse.Issued> mine(@Parameter(hidden = true) @AuthenticationPrincipal Long memberId) {
        // 주의: 보유 쿠폰마다 getCoupon 을 호출하는 N+1 구조다. 보유 쿠폰 수가 많아지면 couponId 일괄 조회로 바꿔야 한다.
        return couponFinder.getMine(memberId).stream()
                .map(issuance -> CouponResponse.Issued.from(
                        issuance, couponFinder.getCoupon(issuance.getCouponId())))
                .toList();
    }

    // MemberCoupon 제거로 경로 변수가 memberCouponId → issuanceId(Issuance PK)로 바뀌었다. 클라이언트도 issuanceId 를 넘겨야 한다.
    @Operation(summary = "쿠폰 사용", description = "보유한 쿠폰(issuanceId)을 사용 처리합니다. JWT 인증이 필요합니다.")
    @PostMapping("/my/{issuanceId}/use")
    public CouponResponse.Issued use(
            @Parameter(description = "발급 내역 ID (Issuance PK)", required = true, example = "1")
            @PathVariable Long issuanceId,
            @Parameter(hidden = true) @AuthenticationPrincipal Long memberId) {
        var issuance = couponRegister.use(issuanceId, memberId);
        return CouponResponse.Issued.from(issuance, couponFinder.getCoupon(issuance.getCouponId()));
    }
}
