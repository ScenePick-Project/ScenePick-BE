package com.project.scenepickbe.user.controller;

import java.time.Instant;
import java.util.List;

import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.project.scenepickbe.common.apiPayload.ApiResponse;
import com.project.scenepickbe.common.apiPayload.code.exception.GeneralException;
import com.project.scenepickbe.common.apiPayload.code.status.ErrorStatus;
import com.project.scenepickbe.common.security.oauth.OAuthAccountService;
import com.project.scenepickbe.common.security.oauth.OAuthIdentity;
import com.project.scenepickbe.common.security.oauth.OAuthLinkAuthorizationRequestRepository;

import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/user/oauth-connections")
@RequiredArgsConstructor
public class OAuthConnectionsController {

	private final OAuthAccountService accounts;
	private final ClientRegistrationRepository registrations;
	private final OAuthLinkAuthorizationRequestRepository repository;

	public record Connection(String provider, boolean connected, boolean available) {
	}
	public record Authorization(String authorizationUrl) {
	}

	@Operation(summary = "소셜 계정 연결 상태", description = "제공자별 연결 여부를 반환하며 외부 식별자는 노출하지 않습니다.")
	@GetMapping
	public ApiResponse<List<Connection>> connections(Authentication authentication) {
		List<String> linked = accounts.providers(authentication.getName());
		return ApiResponse.onSuccess(List.of("naver", "kakao", "google").stream()
			.map(provider -> new Connection(provider, linked.contains(provider.toUpperCase(java.util.Locale.ROOT)),
				registrations.findByRegistrationId(provider) != null)).toList());
	}

	@Operation(summary = "소셜 계정 연결 시작", description = "현재 회원과 OAuth state를 서버 세션에 묶어 10분간 유효한 인증을 시작합니다.")
	@PostMapping(value = "/{provider}", consumes = MediaType.APPLICATION_JSON_VALUE)
	public ApiResponse<Authorization> authorize(@PathVariable String provider, Authentication authentication,
		HttpServletRequest request, HttpServletResponse response) {
		if (!OAuthIdentity.PROVIDERS.contains(provider) || registrations.findByRegistrationId(provider) == null) {
			throw new GeneralException(ErrorStatus._BAD_REQUEST);
		}
		var resolver = new DefaultOAuth2AuthorizationRequestResolver(registrations, "/oauth2/authorization");
		OAuth2AuthorizationRequest original = resolver.resolve(request, provider);
		OAuth2AuthorizationRequest authorization = OAuth2AuthorizationRequest.from(original).attributes(attributes -> {
			attributes.put(OAuthLinkAuthorizationRequestRepository.LINK_USER, authentication.getName());
			attributes.put(OAuthLinkAuthorizationRequestRepository.LINK_DEADLINE,
				Instant.now().plusSeconds(600).getEpochSecond());
		}).build();
		repository.saveAuthorizationRequest(authorization, request, response);
		return ApiResponse.onSuccess(new Authorization(authorization.getAuthorizationRequestUri()));
	}
}
