package com.project.scenepickbe.user;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.registration.*;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.util.UriComponentsBuilder;
import org.testcontainers.containers.OracleContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.project.scenepickbe.common.security.oauth.*;
import com.project.scenepickbe.common.jwt.JwtTokenProvider;
import com.project.scenepickbe.user.controller.OAuthConnectionsController;
import com.project.scenepickbe.user.dao.OAuthConnectionDao;
import com.project.scenepickbe.user.dto.UserRequest;
import com.project.scenepickbe.user.service.UserCommandService;

import com.sun.net.httpserver.HttpServer;
import jakarta.servlet.Filter;
import jakarta.servlet.http.Cookie;

@SpringJUnitConfig(OAuthConnectionsIntegrationTest.Config.class)
@WebAppConfiguration
@TestPropertySource(properties = {"jwt.access-expiration-minutes=5", "jwt.refresh-expiration-days=1"})
@Testcontainers
class OAuthConnectionsIntegrationTest {

	@Container
	static final OracleContainer ORACLE = PasswordChangeIntegrationTest.ORACLE;
	static final Map<String, String> IDS = new ConcurrentHashMap<>();
	static final HttpServer PROVIDER = providerServer();
	@Autowired WebApplicationContext context;
	@Autowired javax.sql.DataSource dataSource;
	@Autowired UserCommandService command;
	@Autowired OAuthAccountService accounts;
	@Autowired OAuthConnectionDao connections;
	@Autowired JwtTokenProvider tokens;
	private final ObjectMapper json = new ObjectMapper();
	private MockMvc mvc;
	private JdbcTemplate db;
	private Cookie access;

	@BeforeEach
	void setUp() {
		mvc = MockMvcBuilders.webAppContextSetup(context)
			.addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
		db = new JdbcTemplate(dataSource);
		db.update("DELETE FROM USER_OAUTH_CONNECTION");
		db.update("DELETE FROM USER_REFRESH_TOKEN");
		db.update("DELETE FROM USERS");
		command.signup(new UserRequest.UserSignUp("owner75", "owner75@example.test", "회원", "old-password"));
		command.signup(new UserRequest.UserSignUp("other75", "other75@example.test", "다른회원", "other-password"));
		access = accessCookie("owner75");
		IDS.put("naver", "naver-identity");
		IDS.put("kakao", "7");
		IDS.put("google", "google-identity");
	}

	@AfterAll
	static void closeProvider() {
		PROVIDER.stop(0);
	}

	@Test
	void requiresLoginAndRejectsUnsupportedProviders() throws Exception {
		mvc.perform(get("/api/v1/user/oauth-connections")).andExpect(status().isUnauthorized());
		mvc.perform(post("/api/v1/user/oauth-connections/naver").contentType(MediaType.APPLICATION_JSON).content("{}"))
			.andExpect(status().isUnauthorized());
		mvc.perform(post("/api/v1/user/oauth-connections/apple").cookie(access)
			.contentType(MediaType.APPLICATION_JSON).content("{}"))
			.andExpect(status().isBadRequest());
		mvc.perform(get("/api/v1/user/oauth-connections").cookie(access))
			.andExpect(status().isOk()).andExpect(jsonPath("$.result.length()").value(3))
			.andExpect(jsonPath("$.result[0].connected").value(false));
	}

	@ParameterizedTest
	@ValueSource(strings = {"naver", "kakao", "google"})
	void linksOnlyAuthenticatedMemberThenSocialLoginReturnsSameLocalId(String provider) throws Exception {
		Flow flow = start(provider);
		mvc.perform(callback(provider, flow).cookie(access)).andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("http://localhost:5173/settings/account?oauth=linked"))
			.andExpect(cookie().doesNotExist("access_token"));
		assertThat(accounts.providers("owner75")).containsExactly(provider.toUpperCase());
		assertThat(accounts.providers("other75")).isEmpty();
		var token = accounts.login(identity(provider));
		assertThat(tokens.getAuthentication(token.getAccessToken()).getName()).isEqualTo("owner75");
		assertThat(command.refresh(token.getRefreshToken()).getAccessToken()).isNotBlank();
		mvc.perform(get("/api/v1/user/oauth-connections").cookie(access))
			.andExpect(jsonPath("$.result[?(@.provider == '" + provider + "')].connected").value(true));
	}

	@Test
	void oneMemberCanConnectAllThreeProvidersAndRepeatSameIdentity() throws Exception {
		for (String provider : List.of("naver", "kakao", "google")) {
			mvc.perform(callback(provider, start(provider)).cookie(access))
				.andExpect(redirectedUrl("http://localhost:5173/settings/account?oauth=linked"));
		}
		mvc.perform(callback("naver", start("naver")).cookie(access))
			.andExpect(redirectedUrl("http://localhost:5173/settings/account?oauth=linked"));
		assertThat(accounts.providers("owner75")).containsExactlyInAnyOrder("NAVER", "KAKAO", "GOOGLE");
		assertThat(db.queryForObject("SELECT COUNT(*) FROM USERS", Integer.class)).isEqualTo(2);
	}

	@Test
	void cannotTakeAnotherMembersIdentityOrReplaceExistingProvider() throws Exception {
		connections.insert("other75", "NAVER", IDS.get("naver"));
		mvc.perform(callback("naver", start("naver")).cookie(access))
			.andExpect(redirectedUrl("http://localhost:5173/settings/account?oauth=failed&reason=account_in_use"));
		connections.insert("owner75", "GOOGLE", "another-google-id");
		mvc.perform(callback("google", start("google")).cookie(access))
			.andExpect(redirectedUrl("http://localhost:5173/settings/account?oauth=failed&reason=provider_already_connected"));
		assertThat(connections.selectUser("NAVER", IDS.get("naver")).getUserId()).isEqualTo("other75");
		assertThat(connections.selectUser("GOOGLE", "another-google-id").getUserId()).isEqualTo("owner75");
	}

	@Test
	void changedLoggedOutExpiredAndDeletedSessionsCannotLink() throws Exception {
		mvc.perform(callback("naver", start("naver")).cookie(accessCookie("other75")))
			.andExpect(redirectedUrl("http://localhost:5173/settings/account?oauth=failed&reason=session_changed"));
		mvc.perform(callback("naver", start("naver")))
			.andExpect(redirectedUrl("http://localhost:5173/settings/account?oauth=failed&reason=session_changed"));
		var expired = new JwtTokenProvider(java.util.Base64.getEncoder().encodeToString(
			"password-test-only-signing-key-not-production".getBytes(StandardCharsets.UTF_8)), -1, 1);
		String expiredAccess = expired.generateToken("owner75", List.of(new SimpleGrantedAuthority("ROLE_USER"))).getAccessToken();
		mvc.perform(callback("naver", start("naver")).cookie(new Cookie("access_token", expiredAccess)))
			.andExpect(redirectedUrl("http://localhost:5173/settings/account?oauth=failed&reason=session_changed"));
		Flow pendingDeletion = start("naver");
		db.update("UPDATE USERS SET DEL_YN='Y' WHERE USER_ID='owner75'");
		mvc.perform(callback("naver", pendingDeletion).cookie(access))
			.andExpect(redirectedUrl("http://localhost:5173/settings/account?oauth=failed&reason=account_unavailable"));
		assertThat(accounts.providers("owner75")).isEmpty();
	}

	@Test
	void mismatchedStateCannotLinkAndCallbackCannotBeReplayed() throws Exception {
		Flow flow = start("naver");
		mvc.perform(get("/login/oauth2/code/naver").session(flow.session()).cookie(access)
			.param("code", "test-code").param("state", "forged"))
			.andExpect(status().is3xxRedirection());
		assertThat(accounts.providers("owner75")).isEmpty();
		Flow valid = start("naver");
		mvc.perform(callback("naver", valid).cookie(access))
			.andExpect(redirectedUrl("http://localhost:5173/settings/account?oauth=linked"));
		mvc.perform(callback("naver", valid).cookie(accessCookie("other75")))
			.andExpect(redirectedUrl("http://localhost:5173/login?oauth=failed&reason=oauth_failed"));
		assertThat(accounts.providers("other75")).isEmpty();
	}

	@Test
	void missingIdentityAndMatchingEmailNeverSilentlyMergeAccounts() {
		assertThatThrownBy(() -> OAuthIdentity.from("naver", Map.of("response", Map.of())))
			.isInstanceOf(org.springframework.security.oauth2.core.OAuth2AuthenticationException.class);
		assertThatThrownBy(() -> accounts.login(new OAuthIdentity("GOOGLE", "new-id", "owner75@example.test", "회원")))
			.isInstanceOf(org.springframework.security.oauth2.core.OAuth2AuthenticationException.class);
		assertThat(accounts.providers("owner75")).isEmpty();
		assertThat(db.queryForObject("SELECT COUNT(*) FROM USERS", Integer.class)).isEqualTo(2);
	}

	@Test
	void ordinarySocialLoginUsesLocalUserIdRoleAndPersistedRefreshToken() throws Exception {
		var started = mvc.perform(get("/oauth2/authorization/kakao")).andExpect(status().is3xxRedirection()).andReturn();
		String state = state(started.getResponse().getRedirectedUrl());
		var response = mvc.perform(callback("kakao", new Flow((MockHttpSession)started.getRequest().getSession(), state)))
			.andExpect(redirectedUrl("http://localhost:5173/oauth/callback")).andReturn().getResponse();
		String accessToken = response.getCookie("access_token").getValue();
		String refreshToken = response.getCookie("refresh_token").getValue();
		String localId = tokens.getAuthentication(accessToken).getName();
		assertThat(localId).startsWith("oauth_").isNotEqualTo("7");
		assertThat(tokens.getAuthentication(accessToken).getAuthorities()).extracting("authority").contains("ROLE_USER");
		assertThat(command.refresh(refreshToken).getAccessToken()).isNotBlank();
		assertThat(accounts.providers(localId)).containsExactly("KAKAO");
	}

	@Test
	void providerDenialReturnsToSettingsWithoutConnecting() throws Exception {
		Flow flow = start("naver");
		mvc.perform(get("/login/oauth2/code/naver").session(flow.session()).cookie(access)
			.param("state", flow.state()).param("error", "access_denied"))
			.andExpect(redirectedUrl("http://localhost:5173/settings/account?oauth=failed&reason=oauth_failed"));
		assertThat(accounts.providers("owner75")).isEmpty();
	}

	@Test
	void concurrentMembersCannotClaimTheSameSocialIdentity() throws Exception {
		var start = new java.util.concurrent.CountDownLatch(1);
		try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
			var attempts = List.of("owner75", "other75").stream().map(user -> executor.submit(() -> {
				start.await();
				try {
					accounts.link(user, accessCookie(user).getValue(), identity("naver"));
					return user;
				} catch (org.springframework.security.oauth2.core.OAuth2AuthenticationException conflict) {
					return "rejected";
				}
			})).toList();
			start.countDown();
			String first = attempts.get(0).get(15, java.util.concurrent.TimeUnit.SECONDS);
			String second = attempts.get(1).get(15, java.util.concurrent.TimeUnit.SECONDS);
			assertThat(List.of(first, second).stream().filter("rejected"::equals).count()).isEqualTo(1);
			assertThat(connections.selectUser("NAVER", IDS.get("naver")).getUserId())
				.isEqualTo(first.equals("rejected") ? second : first);
		}
	}

	private Flow start(String provider) throws Exception {
		var result = mvc.perform(post("/api/v1/user/oauth-connections/" + provider).cookie(access)
			.contentType(MediaType.APPLICATION_JSON).content("{\"userId\":\"other75\"}"))
			.andExpect(status().isOk()).andReturn();
		String url = json.readTree(result.getResponse().getContentAsString()).path("result").path("authorizationUrl").asText();
		assertThat(url).doesNotContain("owner75", "other75");
		return new Flow((MockHttpSession)result.getRequest().getSession(), state(url));
	}

	private static String state(String url) {
		return java.net.URLDecoder.decode(UriComponentsBuilder.fromUri(URI.create(url)).build().getQueryParams().getFirst("state"), StandardCharsets.UTF_8);
	}

	private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder callback(String provider, Flow flow) {
		return get("/login/oauth2/code/" + provider).session(flow.session()).param("state", flow.state()).param("code", "test-code");
	}

	private Cookie accessCookie(String userId) {
		return new Cookie("access_token", tokens.generateToken(userId, List.of(new SimpleGrantedAuthority("ROLE_USER"))).getAccessToken());
	}

	private OAuthIdentity identity(String provider) {
		return new OAuthIdentity(provider.toUpperCase(), IDS.get(provider), provider + "@example.test", "회원");
	}

	private record Flow(MockHttpSession session, String state) {}

	private static HttpServer providerServer() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			server.createContext("/token", exchange -> {
				exchange.getRequestBody().readAllBytes();
				byte[] body = "{\"access_token\":\"test-only\",\"token_type\":\"Bearer\"}".getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().set("Content-Type", "application/json");
				exchange.sendResponseHeaders(200, body.length);
				exchange.getResponseBody().write(body);
				exchange.close();
			});
			server.createContext("/userinfo", exchange -> {
				String provider = exchange.getRequestURI().getPath().substring("/userinfo/".length());
				Map<String, Object> attributes = switch (provider) {
					case "naver" -> Map.of("response", Map.of("id", IDS.get(provider), "email", "naver@example.test", "nickname", "회원"));
					case "kakao" -> Map.of("id", Long.parseLong(IDS.get(provider)), "kakao_account", Map.of("email", "kakao@example.test"));
					default -> Map.of("sub", IDS.get(provider), "email", "google@example.test", "name", "회원");
				};
				byte[] body = new ObjectMapper().writeValueAsBytes(attributes);
				exchange.getResponseHeaders().set("Content-Type", "application/json");
				exchange.sendResponseHeaders(200, body.length);
				exchange.getResponseBody().write(body);
				exchange.close();
			});
			server.start();
			return server;
		} catch (java.io.IOException exception) {
			throw new IllegalStateException(exception);
		}
	}

	@Configuration
	@Import(OAuthConnectionsController.class)
	static class Config extends PasswordChangeIntegrationTest.TestConfig {
		@Override
		@Bean
		ClientRegistrationRepository clientRegistrationRepository() {
			String base = "http://127.0.0.1:" + PROVIDER.getAddress().getPort();
			return new InMemoryClientRegistrationRepository(List.of("naver", "kakao", "google").stream()
				.map(provider -> ClientRegistration.withRegistrationId(provider).clientId("test-client").clientSecret("test-only")
					.authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE).scope("profile")
					.redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
					.authorizationUri(base + "/authorize/" + provider).tokenUri(base + "/token")
					.userInfoUri(base + "/userinfo/" + provider)
					.userNameAttributeName(provider.equals("naver") ? "response" : provider.equals("google") ? "sub" : "id")
					.clientName(provider).build()).toList());
		}
	}
}
