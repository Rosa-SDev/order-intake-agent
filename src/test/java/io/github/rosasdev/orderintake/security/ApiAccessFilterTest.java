package io.github.rosasdev.orderintake.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.core.env.StandardEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNoException;

/** Without a usable key the application must not start, rather than leave the API open. */
class ApiAccessFilterTest {

	private static final SameOriginRequestSource LOCAL = new SameOriginRequestSource(
			RequestSourceConfiguration.LOCAL_HOSTS);

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { "                                        ", "change-me",
			"0123456789012345678901234567890" })
	void refusesToStartWithoutAUsableKey(String key) {
		assertThatExceptionOfType(IllegalStateException.class)
				.isThrownBy(() -> new ApiAccessFilter(key, LOCAL))
				.withMessage("ORDER_INTAKE_API_KEY must be set to a key of at least 32 characters");
	}

	@Test
	void acceptsAKeyOfTheMinimumLength() {
		assertThatNoException()
				.isThrownBy(() -> new ApiAccessFilter("0".repeat(32), LOCAL));
	}

	/**
	 * Reads only the configuration of the application: neither the one that gives the tests a
	 * key nor the key this machine may really have.
	 */
	@Test
	void takesTheKeyFromTheEnvironmentVariable() {
		WebApplicationContextRunner application = new WebApplicationContextRunner()
				.withInitializer(context -> context.getEnvironment()
						.getPropertySources()
						.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME))
				.withInitializer(new ConfigDataApplicationContextInitializer())
				.withUserConfiguration(RequestSourceConfiguration.class, ApiAccessConfiguration.class)
				.withPropertyValues("spring.config.location=classpath:/application.yaml");

		application.withPropertyValues("ORDER_INTAKE_API_KEY=" + "0".repeat(32))
				.run(context -> assertThat(context).hasNotFailed());
		application.withPropertyValues("ORDER_INTAKE_API_KEY=")
				.run(context -> assertThat(context).getFailure()
						.rootCause()
						.hasMessageContaining("ORDER_INTAKE_API_KEY"));
	}

}
