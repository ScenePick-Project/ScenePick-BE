package com.project.scenepickbe.user;

import static org.assertj.core.api.Assertions.*;

import java.sql.DriverManager;
import java.time.Duration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.OracleContainer;
import org.testcontainers.utility.DockerImageName;

class OAuthMigrationTest {

	@Test
	void importsExistingSocialAccountsAndEnforcesIdentityAndProviderOwnership() throws Exception {
		try (var oracle = new OracleContainer(DockerImageName.parse(
			"gvenzl/oracle-xe@sha256:c2682a4216b0fe65537912c4a049c7e5c15a85bb7c94bb8137d5f2d2eef60603"))
			.withUsername("oauth_migration").withPassword("test_only_migration")
			.withStartupTimeout(Duration.ofMinutes(3))) {
			oracle.start();
			Flyway.configure().dataSource(oracle.getJdbcUrl(), oracle.getUsername(), oracle.getPassword())
				.locations("classpath:db/migration").target("7").load().migrate();
			try (var connection = DriverManager.getConnection(oracle.getJdbcUrl(), oracle.getUsername(), oracle.getPassword());
				var statement = connection.createStatement()) {
				statement.executeUpdate("INSERT INTO USERS(USER_ID, EMAIL, USERNAME, PROVIDER, PROVIDER_ID) "
					+ "VALUES('legacy', 'legacy@example.test', 'legacy', 'NAVER', 'original-id')");
				statement.executeUpdate("INSERT INTO USERS(USER_ID, EMAIL, USERNAME) VALUES('local', 'local@example.test', 'local')");
				Flyway.configure().dataSource(oracle.getJdbcUrl(), oracle.getUsername(), oracle.getPassword())
					.locations("classpath:db/migration").load().migrate();
				try (var rows = statement.executeQuery("SELECT USER_ID, PROVIDER, PROVIDER_ID FROM USER_OAUTH_CONNECTION")) {
					assertThat(rows.next()).isTrue();
					assertThat(rows.getString(1)).isEqualTo("legacy");
					assertThat(rows.getString(2)).isEqualTo("NAVER");
					assertThat(rows.getString(3)).isEqualTo("original-id");
					assertThat(rows.next()).isFalse();
				}
				assertThatThrownBy(() -> statement.executeUpdate("INSERT INTO USER_OAUTH_CONNECTION(USER_ID,PROVIDER,PROVIDER_ID) "
					+ "VALUES('local','NAVER','original-id')")).isInstanceOf(java.sql.SQLException.class);
				assertThatThrownBy(() -> statement.executeUpdate("INSERT INTO USER_OAUTH_CONNECTION(USER_ID,PROVIDER,PROVIDER_ID) "
					+ "VALUES('legacy','NAVER','replacement-id')")).isInstanceOf(java.sql.SQLException.class);
				statement.executeUpdate("INSERT INTO USER_OAUTH_CONNECTION(USER_ID,PROVIDER,PROVIDER_ID) "
					+ "VALUES('legacy','GOOGLE','google-id')");
			}
		}
	}
}
