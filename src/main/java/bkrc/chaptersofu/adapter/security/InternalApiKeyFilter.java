package bkrc.chaptersofu.adapter.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * 관리자 앱에서 오는 쿠폰 생성 요청만 공유 API 키로 보호합니다.
 * 일반 사용자 API는 이 필터의 검사를 건너뛰며, 키 비교는 시간 차이 공격을 줄이도록 상수 시간 비교를 사용합니다.
 */
public class InternalApiKeyFilter extends OncePerRequestFilter {
    private static final String API_KEY_HEADER = "X-Internal-Api-Key";
    private static final String COUPON_CREATE_PATH = "/v1/coupons";

    private final byte[] expectedApiKey;

    public InternalApiKeyFilter(String expectedApiKey) {
        if (expectedApiKey == null || expectedApiKey.isBlank()) {
            // 빈 키로 앱이 기동되면 빈 헤더를 인증으로 오인할 수 있으므로 시작 단계에서 실패시킵니다.
            throw new IllegalArgumentException("BKRC_INTERNAL_API_KEY must not be blank");
        }
        this.expectedApiKey = expectedApiKey.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        // 쿠폰 생성 경로에만 API 키를 요구해 기존 사용자 API 인증 흐름에 영향을 주지 않습니다.
        return !("POST".equals(request.getMethod())
                && COUPON_CREATE_PATH.equals(request.getServletPath()));
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String providedApiKey = request.getHeader(API_KEY_HEADER);
        boolean valid = providedApiKey != null && MessageDigest.isEqual(
                expectedApiKey,
                providedApiKey.getBytes(StandardCharsets.UTF_8)
        );

        if (!valid) {
            // 실패 응답에는 키 값이나 비교 정보를 포함하지 않습니다.
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }

        filterChain.doFilter(request, response);
    }
}
