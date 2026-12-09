package com.project.scenepickbe.common.security.oauth;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;

import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;

public record OAuthIdentity(String provider, String providerId, String email, String name) {

	public static final Set<String> PROVIDERS = Set.of("naver", "kakao", "google");

	public static OAuthIdentity from(String provider, Map<String, Object> attributes) {
		if (!PROVIDERS.contains(provider)) {
			throw new OAuth2AuthenticationException(new OAuth2Error("unsupported_provider"));
		}
		Map<?, ?> account = attributes;
		if (provider.equals("naver")) {
			account = attributes.get("response") instanceof Map<?, ?> response ? response : Map.of();
		}
		Object id = account.get(provider.equals("google") ? "sub" : "id");
		if (!(id instanceof String) && !(provider.equals("kakao") && id instanceof Number)) {
			throw new OAuth2AuthenticationException(new OAuth2Error("invalid_provider_identity"));
		}
		String providerId = id.toString();
		if (providerId.isBlank() || providerId.getBytes(StandardCharsets.UTF_8).length > 255) {
			throw new OAuth2AuthenticationException(new OAuth2Error("invalid_provider_identity"));
		}
		if (provider.equals("kakao")) {
			account = attributes.get("kakao_account") instanceof Map<?, ?> kakao ? kakao : Map.of();
		}
		Object name = account.get(provider.equals("naver") ? "nickname" : "name");
		if (provider.equals("kakao") && account.get("profile") instanceof Map<?, ?> profile) {
			name = profile.get("nickname");
		}
		return new OAuthIdentity(provider.toUpperCase(java.util.Locale.ROOT), providerId,
			account.get("email") instanceof String email ? email : null,
			name instanceof String text ? text : null);
	}
}
