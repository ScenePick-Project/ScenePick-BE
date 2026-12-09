package com.project.scenepickbe.user;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.test.util.ReflectionTestUtils;

import com.project.scenepickbe.common.jwt.CookieProvider;
import com.project.scenepickbe.common.security.oauth.*;

class OAuthLinkStateTest {

	@Test
	void oidcPrincipalUsesCommonAccountServiceInsteadOfExternalSubjectAsLocalId() throws Exception {
		var service = mock(OAuthAccountService.class);
		when(service.login(any())).thenReturn(com.project.scenepickbe.common.jwt.dto.JwtToken.builder()
			.accessToken("service-access").refreshToken("service-refresh").build());
		var handler = new OAuth2SuccessHandler(service, new CookieProvider());
		ReflectionTestUtils.setField(handler, "frontendUrl", "http://localhost:5173");
		var principal = new DefaultOidcUser(List.of(new SimpleGrantedAuthority("ROLE_ADMIN")),
			new OidcIdToken("test-only", Instant.now(), Instant.now().plusSeconds(60),
				Map.of("sub", "external-google-id", "name", "Google", "email", "google@example.test")));
		var response = new MockHttpServletResponse();
		handler.onAuthenticationSuccess(new MockHttpServletRequest(), response,
			new OAuth2AuthenticationToken(principal, principal.getAuthorities(), "google"));
		verify(service).login(new OAuthIdentity("GOOGLE", "external-google-id", "google@example.test", "Google"));
		assertThat(response.getRedirectedUrl()).isEqualTo("http://localhost:5173/oauth/callback");
		assertThat(response.getCookie("access_token").getValue()).isEqualTo("service-access");
	}

	@Test
	void onlyMatchingStateCarriesBindingAndBindingIsConsumedOnce() {
		var repository = new OAuthLinkAuthorizationRequestRepository();
		var begin = new MockHttpServletRequest();
		var authorization = OAuth2AuthorizationRequest.authorizationCode().authorizationUri("https://example.test/authorize")
			.clientId("test").redirectUri("https://example.test/callback").state("unguessable-state")
			.attributes(attributes -> {
				attributes.put(OAuthLinkAuthorizationRequestRepository.LINK_USER, "owner");
				attributes.put(OAuthLinkAuthorizationRequestRepository.LINK_DEADLINE, 123L);
			}).build();
		repository.saveAuthorizationRequest(authorization, begin, new MockHttpServletResponse());
		var wrong = new MockHttpServletRequest();
		wrong.setSession(begin.getSession());
		wrong.setParameter("state", "wrong");
		assertThat(repository.removeAuthorizationRequest(wrong, new MockHttpServletResponse())).isNull();
		assertThat(wrong.getAttribute(OAuthLinkAuthorizationRequestRepository.LINK_USER)).isNull();
		var callback = new MockHttpServletRequest();
		callback.setSession(begin.getSession());
		callback.setParameter("state", "unguessable-state");
		assertThat(repository.removeAuthorizationRequest(callback, new MockHttpServletResponse())).isNotNull();
		assertThat(callback.getAttribute(OAuthLinkAuthorizationRequestRepository.LINK_USER)).isEqualTo("owner");
		assertThat(repository.removeAuthorizationRequest(callback, new MockHttpServletResponse())).isNull();
	}

	@Test
	void expiredLinkCannotBecomeLoginOrCreateConnectionEvenForOidcPrincipal() throws Exception {
		var service = mock(OAuthAccountService.class);
		var handler = new OAuth2SuccessHandler(service, new CookieProvider());
		ReflectionTestUtils.setField(handler, "frontendUrl", "http://localhost:5173");
		var request = new MockHttpServletRequest();
		request.setAttribute(OAuthLinkAuthorizationRequestRepository.LINK_USER, "owner");
		request.setAttribute(OAuthLinkAuthorizationRequestRepository.LINK_DEADLINE, Instant.now().minusSeconds(1).getEpochSecond());
		var response = new MockHttpServletResponse();
		var principal = new DefaultOidcUser(List.of(new SimpleGrantedAuthority("ROLE_ADMIN")),
			new OidcIdToken("test-only", Instant.now(), Instant.now().plusSeconds(60),
				Map.of("sub", "external-google-id", "name", "Google")));
		handler.onAuthenticationSuccess(request, response, new OAuth2AuthenticationToken(principal, principal.getAuthorities(), "google"));
		assertThat(response.getRedirectedUrl()).isEqualTo("http://localhost:5173/settings/account?oauth=failed&reason=link_expired");
		verifyNoInteractions(service);
	}
}
