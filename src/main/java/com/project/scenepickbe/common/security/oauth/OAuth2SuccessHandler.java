package com.project.scenepickbe.common.security.oauth;

import java.io.IOException;
import java.time.Instant;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import com.project.scenepickbe.common.jwt.CookieProvider;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class OAuth2SuccessHandler implements AuthenticationSuccessHandler, AuthenticationFailureHandler {

	private final OAuthAccountService accounts;
	private final CookieProvider cookies;
	@Value("${app.frontend-url:http://localhost:5173}")
	private String frontendUrl;

	@Override
	public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
		Authentication authentication) throws IOException {
		OAuth2AuthenticationToken oauth = (OAuth2AuthenticationToken)authentication;
		String provider = oauth.getAuthorizedClientRegistrationId();
		try {
			OAuthIdentity identity = OAuthIdentity.from(provider, oauth.getPrincipal().getAttributes());
			String userId = (String)request.getAttribute(OAuthLinkAuthorizationRequestRepository.LINK_USER);
			if (userId != null) {
				Object deadline = request.getAttribute(OAuthLinkAuthorizationRequestRepository.LINK_DEADLINE);
				if (!(deadline instanceof Long expires) || expires < Instant.now().getEpochSecond()) {
					throw new OAuth2AuthenticationException("link_expired");
				}
				accounts.link(userId, accessToken(request), identity);
				response.sendRedirect(frontendUrl + "/settings/account?oauth=linked");
				return;
			}
			var token = accounts.login(identity);
			response.addHeader(HttpHeaders.SET_COOKIE, cookies.createAccessCookie(token.getAccessToken()).toString());
			response.addHeader(HttpHeaders.SET_COOKIE, cookies.createRefreshCookie(token.getRefreshToken()).toString());
			response.sendRedirect(frontendUrl + "/oauth/callback");
		} catch (OAuth2AuthenticationException exception) {
			failure(request, response, exception.getError().getErrorCode());
		} catch (RuntimeException exception) {
			failure(request, response, "oauth_failed");
		}
	}

	@Override
	public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
		AuthenticationException exception) throws IOException {
		failure(request, response, "oauth_failed");
	}

	private void failure(HttpServletRequest request, HttpServletResponse response, String reason) throws IOException {
		String target = request.getAttribute(OAuthLinkAuthorizationRequestRepository.LINK_USER) == null
			? "/login?oauth=failed" : "/settings/account?oauth=failed";
		// 외부 오류 메시지를 URL로 노출하지 않는다.
		String safeReason = Set.of("account_in_use", "provider_already_connected", "email_in_use",
			"account_unavailable", "session_changed", "link_expired").contains(reason) ? reason : "oauth_failed";
		response.sendRedirect(frontendUrl + target + "&reason=" + safeReason);
	}

	private static String accessToken(HttpServletRequest request) {
		String authorization = request.getHeader("Authorization");
		if (authorization != null && authorization.startsWith("Bearer ")) {
			return authorization.substring(7);
		}
		if (request.getCookies() != null) {
			for (Cookie cookie : request.getCookies()) {
				if (CookieProvider.ACCESS_COOKIE.equals(cookie.getName())) {
					return cookie.getValue();
				}
			}
		}
		return null;
	}
}
