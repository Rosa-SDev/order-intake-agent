package io.github.rosasdev.orderintake;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Runs the tests against a throwaway PostgreSQL container, on the same engine and major
 * version as production. The image is pinned to match {@code compose.yaml}.
 *
 * <p>Public so that tests in the feature packages can import it; every Spring test shares
 * these annotations, so they also share one cached context and therefore one container.
 */
@TestConfiguration(proxyBeanMethods = false)
@Import(ApiClientConfiguration.class)
public class TestcontainersConfiguration {

	@Bean
	@ServiceConnection
	public PostgreSQLContainer postgresContainer() {
		return new PostgreSQLContainer(DockerImageName.parse("postgres:18-alpine"));
	}

}
