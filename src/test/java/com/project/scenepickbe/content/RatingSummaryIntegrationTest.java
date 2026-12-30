package com.project.scenepickbe.content;

import static org.assertj.core.api.Assertions.*;

import java.time.Duration;

import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.OracleContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import com.project.scenepickbe.content.dao.ContentDao;
import com.project.scenepickbe.content.dto.response.ContentResponse.RankedContent;
import com.project.scenepickbe.content.enums.ContentType;

@Testcontainers
class RatingSummaryIntegrationTest {
	@Container
	static final OracleContainer ORACLE = new OracleContainer(DockerImageName.parse(
		"gvenzl/oracle-xe@sha256:c2682a4216b0fe65537912c4a049c7e5c15a85bb7c94bb8137d5f2d2eef60603"))
		.withUsername("rating_test").withPassword("rating_test_only")
		.withStartupTimeout(Duration.ofMinutes(8));

	private static JdbcTemplate db;
	private static SqlSessionFactory sessions;

	@BeforeAll
	static void setup() throws Exception {
		var source = new DriverManagerDataSource(ORACLE.getJdbcUrl(), ORACLE.getUsername(), ORACLE.getPassword());
		db = new JdbcTemplate(source);
		db.execute("CREATE TABLE REVIEW (CONTENT_ID NUMBER, RATING NUMBER(2,1), DEL_YN VARCHAR2(1), USER_ID NUMBER DEFAULT 1)");
		db.execute("CREATE TABLE USERS (USER_ID NUMBER, DEL_YN VARCHAR2(1), BAN_YN VARCHAR2(1))");
		db.execute("CREATE TABLE CONTENT (CONTENT_ID NUMBER, TITLE VARCHAR2(50), POSTER_IMAGE_URL VARCHAR2(100), CONTENT_TYPE VARCHAR2(10))");
		var config = new org.apache.ibatis.session.Configuration();
		config.setMapUnderscoreToCamelCase(true);
		var factory = new SqlSessionFactoryBean();
		factory.setDataSource(source);
		factory.setConfiguration(config);
		factory.setTypeAliasesPackage("com.project.scenepickbe.content.vo");
		factory.setMapperLocations(new ClassPathResource("mybatis/mapper/ContentMapper.xml"));
		sessions = factory.getObject();
	}

	@Test
	void ranksDistinctRatersAcrossAllTimeBeforeApplyingTypeAndLimit() {
		db.update("INSERT INTO USERS SELECT LEVEL, 'N', 'N' FROM DUAL CONNECT BY LEVEL <= 10");
		db.update("INSERT INTO USERS VALUES (11, 'Y', 'N')");
		db.update("INSERT INTO USERS VALUES (12, 'N', 'Y')");
		db.update("INSERT INTO CONTENT SELECT 100 + LEVEL, 'Film', NULL, 'MOVIE' FROM DUAL CONNECT BY LEVEL <= 12");
		db.update("INSERT INTO CONTENT VALUES (200, 'Drama', NULL, 'TV')");
		db.update("INSERT INTO CONTENT VALUES (201, 'Unrated', NULL, 'TV')");
		db.update("INSERT INTO REVIEW SELECT 101, 4.5, 'N', LEVEL FROM DUAL CONNECT BY LEVEL <= 10");
		db.update("INSERT INTO REVIEW SELECT 102, 5, 'N', 1 FROM DUAL CONNECT BY LEVEL <= 20");
		db.update("INSERT INTO REVIEW SELECT 102 + LEVEL, 2, 'N', 1 FROM DUAL CONNECT BY LEVEL <= 10");
		db.update("INSERT INTO REVIEW VALUES (103, NULL, 'N', 2)");
		db.update("INSERT INTO REVIEW VALUES (200, 1, 'N', 1)");
		db.update("INSERT INTO REVIEW VALUES (200, 5, 'Y', 2)");
		db.update("INSERT INTO REVIEW VALUES (200, 5, 'N', 11)");
		db.update("INSERT INTO REVIEW VALUES (200, 5, 'N', 12)");
		db.update("INSERT INTO REVIEW VALUES (201, NULL, 'N', 1)");
		try (var session = sessions.openSession()) {
			var dao = session.getMapper(ContentDao.class);
			var top = dao.selectRanking(null, 5);
			assertThat(top).hasSize(10);
			assertThat(top).extracting(RankedContent::contentId).startsWith(101L, 102L, 103L, 104L);
			assertThat(top.get(1).ratingCount()).isEqualTo(1L);
			assertThat(top.get(1).reviewCount()).isEqualTo(20L);
			assertThat(top.get(2).averageRating()).isEqualByComparingTo("2");
			var tv = dao.selectRanking(ContentType.TV, 5);
			assertThat(tv).extracting(RankedContent::contentId).containsExactly(200L);
			assertThat(tv.get(0).reviewCount()).isEqualTo(1L);
			assertThat(tv.get(0).rankingScore()).isGreaterThan(java.math.BigDecimal.ONE);
		}
	}

	@Test
	void includesUnratedActiveReviewsAsZeroForSelectedContent() {
		try (var session = sessions.openSession(true)) {
			var dao = session.getMapper(ContentDao.class);
			var empty = dao.selectRatingSummary(1L);
			assertThat(empty.averageRating()).isNull();
			assertThat(empty.ratingCount()).isZero();
			db.update("INSERT INTO REVIEW VALUES (1, 3.5, 'N', 1)");
			db.update("INSERT INTO REVIEW VALUES (1, 4, 'N', 1)");
			db.update("INSERT INTO REVIEW VALUES (1, NULL, 'N', 1)");
			db.update("INSERT INTO REVIEW VALUES (1, 1, 'Y', 1)");
			db.update("INSERT INTO REVIEW VALUES (2, 5, 'N', 1)");
			db.update("INSERT INTO REVIEW VALUES (3, NULL, 'N', 1)");
			session.clearCache();
			var summary = dao.selectRatingSummary(1L);
			assertThat(summary.averageRating()).isEqualByComparingTo("2.5");
			assertThat(summary.ratingCount()).isEqualTo(3L);
			var unratedOnly = dao.selectRatingSummary(3L);
			assertThat(unratedOnly.averageRating()).isEqualByComparingTo("0");
			assertThat(unratedOnly.ratingCount()).isEqualTo(1L);
		}
	}
}
