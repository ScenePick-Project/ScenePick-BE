package com.project.scenepickbe.common.security.oauth;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.project.scenepickbe.common.apiPayload.code.exception.GeneralException;
import com.project.scenepickbe.common.jwt.JwtTokenProvider;
import com.project.scenepickbe.common.jwt.dto.JwtToken;
import com.project.scenepickbe.user.dao.OAuthConnectionDao;
import com.project.scenepickbe.user.dao.RefreshTokenDao;
import com.project.scenepickbe.user.dao.UserDao;
import com.project.scenepickbe.user.enums.AuthProvider;
import com.project.scenepickbe.user.enums.Role;
import com.project.scenepickbe.user.vo.UserVo;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class OAuthAccountService {

	private final UserDao users;
	private final OAuthConnectionDao connections;
	private final JwtTokenProvider tokens;
	private final RefreshTokenDao refreshTokens;

	@Transactional(readOnly = true)
	public List<String> providers(String userId) {
		return connections.selectProviders(userId);
	}

	@Transactional
	public void link(String userId, String accessToken, OAuthIdentity identity) {
		try {
			if (accessToken == null || !tokens.getAuthentication(accessToken).getName().equals(userId)) {
				throw failure("session_changed");
			}
		} catch (GeneralException exception) {
			throw failure("session_changed");
		}
		active(users.selectUserById(userId));
		UserVo owner = connections.selectUser(identity.provider(), identity.providerId());
		if (owner != null) {
			if (owner.getUserId().equals(userId)) {
				return;
			}
			throw failure("account_in_use");
		}
		if (connections.selectProviders(userId).contains(identity.provider())) {
			throw failure("provider_already_connected");
		}
		connect(userId, identity);
	}

	@Transactional
	public JwtToken login(OAuthIdentity identity) {
		UserVo user = connections.selectUser(identity.provider(), identity.providerId());
		if (user == null) {
			String email = identity.email();
			if (email != null && !email.isBlank()) {
				if (email.getBytes(StandardCharsets.UTF_8).length > 100 || users.existsByEmail(email)) {
					throw failure("email_in_use");
				}
			} else {
				email = UUID.randomUUID() + "@oauth.scenepick.invalid";
			}
			String name = identity.name() == null || identity.name().isBlank()
				? identity.provider() : identity.name();
			name = name.codePoints().limit(30).collect(StringBuilder::new,
				StringBuilder::appendCodePoint, StringBuilder::append).toString();
			while (name.getBytes(StandardCharsets.UTF_8).length > 30) {
				name = name.substring(0, name.offsetByCodePoints(name.length(), -1));
			}
			user = UserVo.builder().userId("oauth_" + UUID.randomUUID()).email(email).username(name)
				.provider(AuthProvider.valueOf(identity.provider())).providerId(identity.providerId())
				.role(Role.USER).build();
			users.insertUser(user);
			connect(user.getUserId(), identity);
		}
		active(user);
		// 비밀번호 변경의 토큰 폐기와 같은 회원 행을 잠가 발급을 직렬화한다.
		user = active(users.selectUserById(user.getUserId()));
		JwtToken token = tokens.generateToken(user.getUserId(),
			List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name())));
		var payload = tokens.parseRefreshToken(token.getRefreshToken());
		refreshTokens.insertUserRefreshToken(user.getUserId(), token.getRefreshJti(), payload.getExpiresAt());
		return token;
	}

	private void connect(String userId, OAuthIdentity identity) {
		try {
			connections.insert(userId, identity.provider(), identity.providerId());
		} catch (DataIntegrityViolationException exception) {
			throw failure("account_in_use");
		}
	}

	private static UserVo active(UserVo user) {
		if (user == null || "Y".equals(user.getDelYn()) || "Y".equals(user.getBanYn())) {
			throw failure("account_unavailable");
		}
		return user;
	}

	private static OAuth2AuthenticationException failure(String code) {
		return new OAuth2AuthenticationException(new OAuth2Error(code));
	}
}
