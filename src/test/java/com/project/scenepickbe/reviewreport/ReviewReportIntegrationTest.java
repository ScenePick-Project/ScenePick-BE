package com.project.scenepickbe.reviewreport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import org.apache.ibatis.session.SqlSessionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.modelmapper.ModelMapper;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.testcontainers.containers.OracleContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.project.scenepickbe.common.apiPayload.code.exception.ExceptionAdvice;
import com.project.scenepickbe.common.config.SecurityConfig;
import com.project.scenepickbe.common.jwt.CookieProvider;
import com.project.scenepickbe.common.jwt.JwtAuthenticationEntryPoint;
import com.project.scenepickbe.common.jwt.JwtTokenProvider;
import com.project.scenepickbe.common.security.oauth.CustomerOauth2UserService;
import com.project.scenepickbe.common.security.oauth.OAuth2SuccessHandler;
import com.project.scenepickbe.review.controller.ReviewReportController;
import com.project.scenepickbe.review.dao.ReviewReportDao;
import com.project.scenepickbe.review.dto.request.ReviewReportRequest;
import com.project.scenepickbe.review.service.ReviewReportService;
import com.project.scenepickbe.review.vo.ReviewReportVo;

import jakarta.servlet.Filter;
import jakarta.servlet.http.Cookie;

@SpringJUnitConfig(ReviewReportIntegrationTest.TestConfig.class)
@WebAppConfiguration
@TestPropertySource(properties = {"jwt.access-expiration-minutes=5", "jwt.refresh-expiration-days=1"})
@Testcontainers
class ReviewReportIntegrationTest {
	@Container
	static final OracleContainer ORACLE = new OracleContainer(DockerImageName.parse(
		"gvenzl/oracle-xe@sha256:c2682a4216b0fe65537912c4a049c7e5c15a85bb7c94bb8137d5f2d2eef60603"))
		.withUsername("report_test").withPassword("report_test_only")
		.withStartupTimeout(Duration.ofMinutes(8));

	@Autowired
	WebApplicationContext context;
	@Autowired
	DataSource dataSource;
	@Autowired
	ReviewReportService service;
	@Autowired
	JwtTokenProvider jwt;
	@MockitoSpyBean
	ReviewReportDao reports;
	private MockMvc mvc;
	private JdbcTemplate db;

	@BeforeEach
	void setUp() {
		mvc = MockMvcBuilders.webAppContextSetup(context)
			.addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
		db = new JdbcTemplate(dataSource);
		db.update("DELETE FROM REVIEW_REPORT");
		db.update("DELETE FROM REVIEW");
		db.update("DELETE FROM CONTENT");
		db.update("DELETE FROM USERS");
		for (String id : List.of("author", "reporter", "other")) {
			db.update("INSERT INTO USERS (USER_ID, EMAIL, USERNAME) VALUES (?, ?, ?)", id, id + "@example.com", id);
		}
		db.update("INSERT INTO CONTENT (CONTENT_ID, TITLE) VALUES (1, 'Test')");
		db.update("INSERT INTO REVIEW (REVIEW_ID, CONTENT_ID, USER_ID, REVIEW_BODY, IS_SPOILER) "
			+ "VALUES (1, 1, 'author', '신고 당시 내용', 0)");
	}

	private Cookie access(String id) {
		return new Cookie("access_token", jwt.generateToken(id,
			List.of(new SimpleGrantedAuthority("ROLE_USER"))).getAccessToken());
	}

	private MockHttpServletRequestBuilder report(String reason) {
		return post("/api/v1/reviews/1/reports").contentType(MediaType.APPLICATION_JSON)
			.content("{\"reason\":\"" + reason + "\",\"reporterId\":\"other\",\"reportedUserId\":\"other\"}");
	}

	@Test
	void savesEvidenceWithServerIdentitiesAndRejectsDuplicates() throws Exception {
		mvc.perform(report("SPOILER").cookie(access("reporter"))).andExpect(status().isOk())
			.andExpect(jsonPath("$.result.reportId").isNumber());
		var row = db.queryForMap("SELECT REPORTER_ID, REPORTED_USER_ID, REASON, CREATED_AT FROM REVIEW_REPORT");
		assertThat(row).containsEntry("REPORTER_ID", "reporter").containsEntry("REPORTED_USER_ID", "author")
			.containsEntry("REASON", "SPOILER");
		assertThat(row.get("CREATED_AT")).isNotNull();
		mvc.perform(report("ADVERTISEMENT").cookie(access("reporter"))).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("REVIEW4091"));
		mvc.perform(report("INAPPROPRIATE").cookie(access("other"))).andExpect(status().isOk());
		assertThat(count()).isEqualTo(2);
	}

	@Test
	void rejectsAnonymousSelfMissingAndDeletedAccounts() throws Exception {
		mvc.perform(report("SPOILER")).andExpect(status().isUnauthorized());
		mvc.perform(report("SPOILER").cookie(access("author"))).andExpect(status().isForbidden());
		mvc.perform(report("SPOILER").cookie(access("missing"))).andExpect(status().isUnauthorized());
		db.update("UPDATE USERS SET DEL_YN = 'Y' WHERE USER_ID = 'reporter'");
		mvc.perform(report("SPOILER").cookie(access("reporter"))).andExpect(status().isUnauthorized());
		db.update("UPDATE USERS SET DEL_YN = 'Y' WHERE USER_ID = 'author'");
		mvc.perform(report("SPOILER").cookie(access("other"))).andExpect(status().isNotFound());
		assertThat(count()).isZero();
	}

	@Test
	void rejectsInvalidReasonsAndUnavailableReviews() throws Exception {
		for (String reason : List.of("", "OTHER", "spoiler")) {
			mvc.perform(report(reason).cookie(access("reporter"))).andExpect(status().isBadRequest());
		}
		mvc.perform(post("/api/v1/reviews/1/reports").cookie(access("reporter"))
			.contentType(MediaType.APPLICATION_JSON).content("{}")) .andExpect(status().isBadRequest());
		db.update("UPDATE REVIEW SET DEL_YN = 'Y' WHERE REVIEW_ID = 1");
		mvc.perform(report("SPOILER").cookie(access("reporter"))).andExpect(status().isNotFound());
		db.update("DELETE FROM REVIEW");
		mvc.perform(report("SPOILER").cookie(access("reporter"))).andExpect(status().isNotFound());
		assertThat(count()).isZero();
	}

	@Test
	void preservesSnapshotAfterReviewEditSoftAndHardDeletion() {
		service.report(1L, "reporter", new ReviewReportRequest("SPOILER"));
		db.update("UPDATE REVIEW SET REVIEW_BODY = '수정', DEL_YN = 'Y' WHERE REVIEW_ID = 1");
		assertThat(db.queryForObject("SELECT REVIEW_BODY FROM REVIEW_REPORT", String.class)).isEqualTo("신고 당시 내용");
		db.update("DELETE FROM REVIEW");
		assertThat(count()).isEqualTo(1);
		assertThat(db.queryForObject("SELECT REVIEW_ID FROM REVIEW_REPORT", Long.class)).isNull();
		assertThat(db.queryForObject("SELECT REVIEW_BODY FROM REVIEW_REPORT", String.class)).isEqualTo("신고 당시 내용");
	}

	@Test
	void withdrawalUnlinksBothAccountsAndIndirectReviewReference() {
		service.report(1L, "reporter", new ReviewReportRequest("SPOILER"));
		db.update("UPDATE USERS SET DEL_YN = 'Y' WHERE USER_ID = 'reporter'");
		assertThat(db.queryForObject("SELECT REPORTER_ID FROM REVIEW_REPORT", String.class)).isNull();
		db.update("UPDATE USERS SET DEL_YN = 'Y' WHERE USER_ID = 'author'");
		assertThat(db.queryForObject("SELECT REPORTED_USER_ID FROM REVIEW_REPORT", String.class)).isNull();
		assertThat(db.queryForObject("SELECT REVIEW_ID FROM REVIEW_REPORT", Long.class)).isNull();
		assertThat(count()).isEqualTo(1);
	}

	@Test
	void hardAccountDeletionPreservesEvidence() {
		service.report(1L, "reporter", new ReviewReportRequest("SPOILER"));
		db.update("DELETE FROM USERS WHERE USER_ID IN ('author', 'reporter')");
		var row = db.queryForMap("SELECT REPORTER_ID, REPORTED_USER_ID, REVIEW_ID FROM REVIEW_REPORT");
		assertThat(row.values()).containsOnlyNulls();
		assertThat(db.queryForObject("SELECT REVIEW_BODY FROM REVIEW_REPORT", String.class)).isEqualTo("신고 당시 내용");
	}

	@Test
	void concurrentReportsStoreOnlyOnce() throws Exception {
		var start = new CountDownLatch(1);
		try (var executor = Executors.newFixedThreadPool(2)) {
			var results = new java.util.ArrayList<java.util.concurrent.Future<Integer>>();
			for (int i = 0; i < 2; i++) {
				results.add(executor.submit(() -> {
					start.await();
					return mvc.perform(report("SPOILER").cookie(access("reporter")))
						.andReturn().getResponse().getStatus();
				}));
			}
			start.countDown();
			assertThat(List.of(results.get(0).get(20, TimeUnit.SECONDS), results.get(1).get(20, TimeUnit.SECONDS)))
				.containsExactlyInAnyOrder(200, 409);
		}
		assertThat(count()).isEqualTo(1);
	}

	@Test
	void storageFailureDoesNotReturnSuccessOrEvidence() throws Exception {
		doThrow(new DataAccessResourceFailureException("private evidence SQL"))
			.when(reports).insertReport(any(ReviewReportVo.class));
		try {
			mvc.perform(report("SPOILER").cookie(access("reporter"))).andExpect(status().isInternalServerError())
				.andExpect(jsonPath("$.code").value("COMMON500")).andExpect(jsonPath("$.result").doesNotExist());
			assertThat(count()).isZero();
		} finally {
			reset(reports);
		}
	}

	private int count() {
		return db.queryForObject("SELECT COUNT(*) FROM REVIEW_REPORT", Integer.class);
	}

	@Configuration
	@EnableWebMvc
	@EnableTransactionManagement
	@MapperScan("com.project.scenepickbe.review.dao")
	@Import({ReviewReportController.class, ReviewReportService.class, SecurityConfig.class,
		ExceptionAdvice.class, JwtAuthenticationEntryPoint.class, CookieProvider.class})
	static class TestConfig {
		@Bean
		com.project.scenepickbe.user.dao.UserDao userDao(SqlSessionFactory factory) {
			factory.getConfiguration().addMapper(com.project.scenepickbe.user.dao.UserDao.class);
			return new org.mybatis.spring.SqlSessionTemplate(factory).getMapper(com.project.scenepickbe.user.dao.UserDao.class);
		}

		@Bean
		DataSource dataSource() {
			return new DriverManagerDataSource(ORACLE.getJdbcUrl(), ORACLE.getUsername(), ORACLE.getPassword());
		}

		@Bean(initMethod = "migrate")
		Flyway flyway(DataSource dataSource) {
			return Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load();
		}

		@Bean
		@DependsOn("flyway")
		SqlSessionFactory sqlSessionFactory(DataSource dataSource) throws Exception {
			var factory = new SqlSessionFactoryBean();
			factory.setDataSource(dataSource);
			factory.setTypeAliasesPackage("com.project.scenepickbe.review.vo");
			var resources = new PathMatchingResourcePatternResolver();
			factory.setMapperLocations(resources.getResource("classpath:mybatis/mapper/ReviewReportMapper.xml"));
			var configuration = new org.apache.ibatis.session.Configuration();
			configuration.setMapUnderscoreToCamelCase(true);
			factory.setConfiguration(configuration);
			return factory.getObject();
		}

		@Bean
		DataSourceTransactionManager transactionManager(DataSource dataSource) {
			return new DataSourceTransactionManager(dataSource);
		}

		@Bean
		ObjectMapper objectMapper() {
			return new ObjectMapper();
		}

		@Bean
		ModelMapper modelMapper() {
			return new ModelMapper();
		}

		@Bean
		JwtTokenProvider jwtTokenProvider() {
			return new JwtTokenProvider(Base64.getEncoder().encodeToString(
				"password-test-only-signing-key-not-production".getBytes(StandardCharsets.UTF_8)), 5, 1);
		}

		@Bean
		CustomerOauth2UserService oauth2UserService() {
			return mock(CustomerOauth2UserService.class);
		}

		@Bean
		OAuth2SuccessHandler oauth2SuccessHandler(JwtTokenProvider tokens, CookieProvider cookies) {
			return mock(OAuth2SuccessHandler.class);
		}

		@Bean
		ClientRegistrationRepository clientRegistrationRepository() {
			return new InMemoryClientRegistrationRepository(ClientRegistration.withRegistrationId("test")
				.clientId("test-client").clientSecret("test-only")
				.authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
				.redirectUri("http://localhost/login/oauth2/code/test")
				.authorizationUri("http://localhost/oauth/authorize").tokenUri("http://localhost/oauth/token")
				.userInfoUri("http://localhost/oauth/userinfo").userNameAttributeName("id").clientName("test").build());
		}
	}
}
