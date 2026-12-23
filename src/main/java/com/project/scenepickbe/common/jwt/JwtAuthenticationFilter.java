package com.project.scenepickbe.common.jwt;

import com.project.scenepickbe.common.apiPayload.code.exception.GeneralException;
import com.project.scenepickbe.common.apiPayload.code.status.ErrorStatus;
import com.project.scenepickbe.user.dao.UserDao;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@RequiredArgsConstructor
@Log4j2
public class JwtAuthenticationFilter extends OncePerRequestFilter {

	private final JwtTokenProvider jwtTokenProvider;
	private final JwtAuthenticationEntryPoint entryPoint;
	private final RequestMatcher publicReadEndpoints;
	private final UserDao users;

	public static final String ACCESS_TOKEN_COOKIE = "access_token";

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		String path = request.getRequestURI().substring(request.getContextPath().length());
		// 인증 갱신/종료 경로는 남아 있는 access cookie와 무관하게 자체 자격 증명을 검사한다.
		return "POST".equals(request.getMethod()) && java.util.Set.of(
			"/api/v1/user/login", "/api/v1/user/signup", "/api/v1/user/refresh", "/api/v1/user/logout").contains(path);
	}

	@Override
	protected void doFilterInternal(
		HttpServletRequest request,
		HttpServletResponse response,
		FilterChain filterChain
	) throws ServletException, IOException {

		// 헤더에서 토큰 추출 시도
		String accessToken = resolveToken(request);

		// 헤더에 없는 경우 기존처럼 쿠키에서 추출 시도
		if (!StringUtils.hasText(accessToken)) {
			accessToken = resolveCookie(request, ACCESS_TOKEN_COOKIE);
		}

		// access token이 있으면 인증 세팅 시도
		if (StringUtils.hasText(accessToken)) {
			try {
				Authentication authentication = jwtTokenProvider.getAuthentication(accessToken);
				if (!users.isActive(authentication.getName())) {
					throw new GeneralException(ErrorStatus.JWT_INVALID);
				}
				SecurityContextHolder.getContext().setAuthentication(authentication);
			} catch (GeneralException e) {
				SecurityContextHolder.clearContext();

				if (publicReadEndpoints.matches(request)) {
					filterChain.doFilter(request, response);
					return;
				}

				request.setAttribute("JWT_ERROR_REASON", e.getErrorReasonHttpStatus());

				entryPoint.commence(
					request,
					response,
					new org.springframework.security.core.AuthenticationException("JWT 인증 실패", e) {
					}
				);

				return;
			}
		}

		// 다음 필터로 진행
		filterChain.doFilter(request, response);
	}

	// 헤더에서 Bearer 토큰을 꺼내는 메서드
	private String resolveToken(HttpServletRequest request) {
		String bearerToken = request.getHeader("Authorization");
		if (StringUtils.hasText(bearerToken) && bearerToken.startsWith("Bearer ")) {
			return bearerToken.substring(7);
		}
		return null;
	}

	private String resolveCookie(HttpServletRequest request, String cookieName) {
		Cookie[] cookies = request.getCookies();
		if (cookies == null)
			return null;

		for (Cookie cookie : cookies) {
			if (cookieName.equals(cookie.getName())) {
				return cookie.getValue();
			}
		}
		return null;
	}
}
