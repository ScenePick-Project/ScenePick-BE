package com.project.scenepickbe.user;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Duration;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.containers.OracleContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import com.project.scenepickbe.common.jwt.JwtTokenProvider;
import com.project.scenepickbe.common.security.oauth.OAuthAccountService;
import com.project.scenepickbe.common.security.oauth.OAuthIdentity;
import com.project.scenepickbe.user.dao.RefreshTokenDao;
import com.project.scenepickbe.user.dto.UserRequest;
import com.project.scenepickbe.user.service.UserCommandService;
import jakarta.servlet.Filter;
import jakarta.servlet.http.Cookie;

@SpringJUnitConfig(WithdrawalIntegrationTest.Config.class)
@WebAppConfiguration
@TestPropertySource(properties = {"jwt.access-expiration-minutes=5", "jwt.refresh-expiration-days=1"})
@Testcontainers
class WithdrawalIntegrationTest {
	@Container
	static final OracleContainer ORACLE = new OracleContainer(DockerImageName.parse(
		"gvenzl/oracle-xe@sha256:c2682a4216b0fe65537912c4a049c7e5c15a85bb7c94bb8137d5f2d2eef60603"))
		.withUsername("withdrawal_test").withPassword("withdrawal_test_only")
		.withStartupTimeout(Duration.ofMinutes(3));
	@Autowired WebApplicationContext context;
	@Autowired DataSource dataSource;
	@Autowired UserCommandService command;
	@Autowired JwtTokenProvider jwt;
	@Autowired OAuthAccountService oauth;
	@MockitoSpyBean RefreshTokenDao refreshTokens;
	MockMvc mvc;
	JdbcTemplate db;

	@BeforeEach
	void setUp() {
		// This fixture must never use the development or production database.
		assertThat(((DriverManagerDataSource) dataSource).getUrl()).isEqualTo(ORACLE.getJdbcUrl());
		mvc = MockMvcBuilders.webAppContextSetup(context)
			.addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
		db = new JdbcTemplate(dataSource);
		db.update("DELETE FROM USER_OAUTH_CONNECTION");
		db.update("DELETE FROM USER_REFRESH_TOKEN");
		db.update("DELETE FROM REVIEW_REPORT");
		db.update("DELETE FROM REVIEW");
		db.update("DELETE FROM CONTENT");
		db.update("DELETE FROM USERS");
		for (String id : List.of("withdraw_test", "keep_test")) {
			command.signup(new UserRequest.UserSignUp(id, id + "@example.invalid", "테스트", "test-password"));
		}
	}

	@Test
	void withdrawsOnlyAuthenticatedMemberAndRejectsAllOldSessions() throws Exception {
		var first = command.login(new UserRequest.UserLogin("withdraw_test", "test-password"));
		var second = command.login(new UserRequest.UserLogin("withdraw_test", "test-password"));
		var other = command.login(new UserRequest.UserLogin("keep_test", "test-password"));
		db.update("UPDATE USERS SET PHONE='01000000000', BIO='private', PROFILE_IMAGE_KEY='private-key' WHERE USER_ID='withdraw_test'");
		var session = new org.springframework.mock.web.MockHttpSession();
		mvc.perform(post("/api/v1/user/withdrawal").cookie(new Cookie("access_token", first.getAccessToken()))
			.session(session).contentType(MediaType.APPLICATION_JSON)
			.content("{\"confirmation\":\"회원 탈퇴\",\"currentPassword\":\"test-password\",\"userId\":\"keep_test\"}"))
			.andExpect(status().isOk()).andExpect(cookie().maxAge("access_token", 0))
			.andExpect(cookie().maxAge("refresh_token", 0));
		assertThat(session.isInvalid()).isTrue();
		assertThat(db.queryForObject("SELECT DEL_YN FROM USERS WHERE USER_ID='withdraw_test'", String.class)).isEqualTo("Y");
		assertThat(db.queryForObject("SELECT COUNT(*) FROM USERS WHERE USER_ID='withdraw_test' AND DELETED_AT IS NOT NULL AND PASSWORD IS NULL AND PHONE IS NULL AND BIO IS NULL AND PROFILE_IMAGE_KEY IS NULL", Integer.class)).isEqualTo(1);
		for (var token : List.of(first, second)) {
			mvc.perform(get("/api/v1/user/me").cookie(new Cookie("access_token", token.getAccessToken())))
				.andExpect(status().isUnauthorized());
			mvc.perform(post("/api/v1/user/withdrawal").header("Authorization", "Bearer " + token.getAccessToken())
				.contentType(MediaType.APPLICATION_JSON).content(body("test-password")))
				.andExpect(status().isUnauthorized());
			assertThatThrownBy(() -> command.refresh(token.getRefreshToken())).isInstanceOf(RuntimeException.class);
			mvc.perform(post("/api/v1/user/refresh").cookie(new Cookie("access_token", token.getAccessToken()),
				new Cookie("refresh_token", token.getRefreshToken()))).andExpect(status().isUnauthorized());
		}
		assertThatThrownBy(() -> command.login(new UserRequest.UserLogin("withdraw_test", "test-password")))
			.isInstanceOf(RuntimeException.class);
		assertThat(command.refresh(other.getRefreshToken()).getAccessToken()).isNotBlank();
		assertThat(command.login(new UserRequest.UserLogin("keep_test", "test-password")).getAccessToken()).isNotBlank();
		mvc.perform(post("/api/v1/user/login").cookie(new Cookie("access_token", first.getAccessToken()))
			.contentType(MediaType.APPLICATION_JSON).content("{\"loginId\":\"keep_test\",\"password\":\"test-password\"}"))
			.andExpect(status().isOk());
		mvc.perform(post("/api/v1/user/logout").cookie(new Cookie("access_token", first.getAccessToken()),
			new Cookie("refresh_token", first.getRefreshToken())))
			.andExpect(status().isOk()).andExpect(cookie().maxAge("access_token", 0));
	}

	@Test
	void wrongOrMissingPasswordDoesNotWithdrawOrRevoke() throws Exception {
		var token = command.login(new UserRequest.UserLogin("withdraw_test", "test-password"));
		for (String value : List.of("wrong-password", "", "가".repeat(25))) {
			mvc.perform(post("/api/v1/user/withdrawal").cookie(access("withdraw_test"))
				.contentType(MediaType.APPLICATION_JSON).content(body(value)))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("USER4006"))
				.andExpect(cookie().doesNotExist("access_token"));
		}
		assertThat(command.refresh(token.getRefreshToken()).getAccessToken()).isNotBlank();
		assertThat(db.queryForObject("SELECT DEL_YN FROM USERS WHERE USER_ID='withdraw_test'", String.class)).isEqualTo("N");
	}

	@ParameterizedTest
	@ValueSource(strings = {"{}", "{\"confirmation\":\"탈퇴\"}", "{\"confirmation\":null}", "{\"confirmation\":\"회원 탈퇴 \"}"})
	void rejectsMissingOrIncorrectConfirmation(String body) throws Exception {
		mvc.perform(post("/api/v1/user/withdrawal").cookie(access("withdraw_test"))
			.contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
		assertThat(command.login(new UserRequest.UserLogin("withdraw_test", "test-password")).getAccessToken()).isNotBlank();
	}

	@Test
	void rejectsAnonymousAndFormRequests() throws Exception {
		mvc.perform(post("/api/v1/user/withdrawal").contentType(MediaType.APPLICATION_JSON)
			.content(body("test-password"))).andExpect(status().isUnauthorized());
		mvc.perform(post("/api/v1/user/withdrawal").cookie(access("withdraw_test"))
			.contentType(MediaType.APPLICATION_FORM_URLENCODED).param("confirmation", "회원 탈퇴"))
			.andExpect(status().isUnsupportedMediaType());
	}

	@Test
	void socialOnlyWithdrawalCannotResurrectThroughOAuthOrLink() throws Exception {
		var identity = new OAuthIdentity("GOOGLE", "withdraw-test-google", "social@example.invalid", "소셜테스트");
		var token = oauth.login(identity);
		String id = jwt.getAuthentication(token.getAccessToken()).getName();
		mvc.perform(post("/api/v1/user/withdrawal").cookie(new Cookie("access_token", token.getAccessToken()))
			.contentType(MediaType.APPLICATION_JSON).content("{\"confirmation\":\"회원 탈퇴\"}"))
			.andExpect(status().isOk());
		assertThatThrownBy(() -> oauth.login(identity)).isInstanceOf(RuntimeException.class);
		assertThatThrownBy(() -> oauth.link(id, token.getAccessToken(), new OAuthIdentity("NAVER", "withdraw-test-naver", null, null)))
			.isInstanceOf(RuntimeException.class);
		assertThat(db.queryForObject("SELECT COUNT(*) FROM USER_OAUTH_CONNECTION WHERE USER_ID=?", Integer.class, id)).isEqualTo(1);
	}

	@Test
	void linkedLocalAccountStillRequiresPassword() throws Exception {
		var token = command.login(new UserRequest.UserLogin("withdraw_test", "test-password"));
		oauth.link("withdraw_test", token.getAccessToken(), new OAuthIdentity("KAKAO", "withdraw-linked", null, null));
		mvc.perform(post("/api/v1/user/withdrawal").cookie(access("withdraw_test"))
			.contentType(MediaType.APPLICATION_JSON).content("{\"confirmation\":\"회원 탈퇴\"}"))
			.andExpect(status().isBadRequest());
	}

	@Test
	void preservesReviewAndAccountIdentifiersButClearsProfile() {
		db.update("INSERT INTO CONTENT(CONTENT_ID,TITLE) VALUES(1,'test')");
		db.update("INSERT INTO REVIEW(REVIEW_ID,CONTENT_ID,USER_ID,REVIEW_BODY,IS_SPOILER) VALUES(1,1,'withdraw_test','test review',0)");
		db.update("INSERT INTO REVIEW(REVIEW_ID,CONTENT_ID,USER_ID,REVIEW_BODY,IS_SPOILER) VALUES(2,1,'keep_test','other review',0)");
		db.update("INSERT INTO REVIEW_REPORT(REVIEW_ID,REPORTER_ID,REPORTED_USER_ID,REVIEW_BODY,REASON) VALUES(1,'keep_test','withdraw_test','snapshot','SPOILER')");
		db.update("INSERT INTO REVIEW_REPORT(REVIEW_ID,REPORTER_ID,REPORTED_USER_ID,REVIEW_BODY,REASON) VALUES(2,'withdraw_test','keep_test','other snapshot','SPOILER')");
		command.withdraw("withdraw_test", new UserRequest.Withdrawal("회원 탈퇴", "test-password"));
		assertThat(db.queryForObject("SELECT COUNT(*) FROM REVIEW WHERE USER_ID='withdraw_test' AND DEL_YN='N'", Integer.class)).isEqualTo(1);
		assertThat(db.queryForObject("SELECT COUNT(*) FROM REVIEW_REPORT WHERE DBMS_LOB.COMPARE(REVIEW_BODY, TO_CLOB('snapshot'))=0 AND REPORTED_USER_ID IS NULL AND REVIEW_ID IS NULL AND REPORTER_ID='keep_test'", Integer.class)).isEqualTo(1);
		assertThat(db.queryForObject("SELECT COUNT(*) FROM REVIEW_REPORT WHERE DBMS_LOB.COMPARE(REVIEW_BODY, TO_CLOB('other snapshot'))=0 AND REPORTER_ID IS NULL AND REPORTED_USER_ID='keep_test' AND REVIEW_ID=2", Integer.class)).isEqualTo(1);
		assertThat(db.queryForObject("SELECT USERNAME FROM USERS WHERE USER_ID='withdraw_test'", String.class)).isEqualTo("탈퇴한 사용자");
		assertThatThrownBy(() -> command.signup(new UserRequest.UserSignUp("withdraw_test", "new@example.invalid", "테스트", "test-password"))).isInstanceOf(RuntimeException.class);
	}

	@Test
	void rollsBackWithdrawalIfRefreshRevocationFails() {
		var token = command.login(new UserRequest.UserLogin("withdraw_test", "test-password"));
		doThrow(new org.springframework.dao.DataAccessResourceFailureException("test failure"))
			.when(refreshTokens).revokeAllUserRefreshTokens("withdraw_test");
		try {
			assertThatThrownBy(() -> command.withdraw("withdraw_test", new UserRequest.Withdrawal("회원 탈퇴", "test-password")))
				.isInstanceOf(org.springframework.dao.DataAccessResourceFailureException.class);
		} finally { reset(refreshTokens); }
		assertThat(db.queryForObject("SELECT DEL_YN FROM USERS WHERE USER_ID='withdraw_test'", String.class)).isEqualTo("N");
		assertThat(command.refresh(token.getRefreshToken()).getAccessToken()).isNotBlank();
	}

	@Test
	void concurrentRefreshCannotCreateASessionAfterWithdrawal() throws Exception {
		var token = command.login(new UserRequest.UserLogin("withdraw_test", "test-password"));
		var observed = new java.util.concurrent.CountDownLatch(1);
		doAnswer(invocation -> {
			Object result = new org.mybatis.spring.SqlSessionTemplate(context.getBean(org.apache.ibatis.session.SqlSessionFactory.class))
				.getMapper(RefreshTokenDao.class).existsActive("withdraw_test", token.getRefreshJti());
			observed.countDown();
			return result;
		}).when(refreshTokens).existsActive("withdraw_test", token.getRefreshJti());
		var transaction = new org.springframework.transaction.support.TransactionTemplate(
			context.getBean(org.springframework.transaction.PlatformTransactionManager.class));
		try (var executor = java.util.concurrent.Executors.newSingleThreadExecutor()) {
			var future = transaction.execute(status -> {
				command.withdraw("withdraw_test", new UserRequest.Withdrawal("회원 탈퇴", "test-password"));
				var refresh = executor.submit(() -> command.refresh(token.getRefreshToken()));
				try {
					assertThat(observed.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					throw new IllegalStateException(e);
				}
				return refresh;
			});
			assertThatThrownBy(() -> future.get(10, java.util.concurrent.TimeUnit.SECONDS))
				.isInstanceOf(java.util.concurrent.ExecutionException.class);
		} finally { reset(refreshTokens); }
		assertThat(db.queryForObject("SELECT COUNT(*) FROM USER_REFRESH_TOKEN WHERE USER_ID='withdraw_test' AND REVOKED_YN='N'", Integer.class)).isZero();
	}

	@Test
	void expiredInvalidAndBannedSessionsCannotWithdraw() throws Exception {
		var expired = new JwtTokenProvider(java.util.Base64.getEncoder().encodeToString(
			"password-test-only-signing-key-not-production".getBytes(java.nio.charset.StandardCharsets.UTF_8)), -1, 1);
		String token = expired.generateToken("withdraw_test", List.of(new SimpleGrantedAuthority("ROLE_USER"))).getAccessToken();
		for (String value : List.of(token, "invalid")) {
			mvc.perform(post("/api/v1/user/withdrawal").cookie(new Cookie("access_token", value))
				.contentType(MediaType.APPLICATION_JSON).content(body("test-password")))
				.andExpect(status().isUnauthorized());
		}
		db.update("UPDATE USERS SET BAN_YN='Y' WHERE USER_ID='withdraw_test'");
		mvc.perform(post("/api/v1/user/withdrawal").cookie(access("withdraw_test"))
			.contentType(MediaType.APPLICATION_JSON).content(body("test-password")))
			.andExpect(status().isUnauthorized());
		assertThat(db.queryForObject("SELECT DEL_YN FROM USERS WHERE USER_ID='withdraw_test'", String.class)).isEqualTo("N");
	}

	private Cookie access(String id) {
		return new Cookie("access_token", jwt.generateToken(id, List.of(new SimpleGrantedAuthority("ROLE_USER"))).getAccessToken());
	}
	private String body(String password) {
		return "{\"confirmation\":\"회원 탈퇴\",\"currentPassword\":\"" + password + "\"}";
	}
	@Configuration
	static class Config extends PasswordChangeIntegrationTest.TestConfig {
		@Override @Bean DataSource dataSource() {
			return new DriverManagerDataSource(ORACLE.getJdbcUrl(), ORACLE.getUsername(), ORACLE.getPassword());
		}
	}
}
