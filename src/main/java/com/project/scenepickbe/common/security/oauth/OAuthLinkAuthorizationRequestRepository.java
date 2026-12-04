package com.project.scenepickbe.common.security.oauth;

import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizationRequestRepository;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

public class OAuthLinkAuthorizationRequestRepository
	implements AuthorizationRequestRepository<OAuth2AuthorizationRequest> {

	public static final String LINK_USER = "scenepick.link.user";
	public static final String LINK_DEADLINE = "scenepick.link.deadline";
	private final HttpSessionOAuth2AuthorizationRequestRepository delegate =
		new HttpSessionOAuth2AuthorizationRequestRepository();

	@Override
	public OAuth2AuthorizationRequest loadAuthorizationRequest(HttpServletRequest request) {
		return delegate.loadAuthorizationRequest(request);
	}

	@Override
	public void saveAuthorizationRequest(OAuth2AuthorizationRequest authorizationRequest,
		HttpServletRequest request, HttpServletResponse response) {
		delegate.saveAuthorizationRequest(authorizationRequest, request, response);
	}

	@Override
	public OAuth2AuthorizationRequest removeAuthorizationRequest(HttpServletRequest request, HttpServletResponse response) {
		OAuth2AuthorizationRequest authorization = delegate.removeAuthorizationRequest(request, response);
		if (authorization != null && authorization.getAttribute(LINK_USER) != null) {
			request.setAttribute(LINK_USER, authorization.getAttribute(LINK_USER));
			request.setAttribute(LINK_DEADLINE, authorization.getAttribute(LINK_DEADLINE));
		}
		return authorization;
	}
}
