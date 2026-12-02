package io.github.rosasdev.orderintake.shared;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.annotation.UserConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class HandlingPropertiesTest {

	private final ApplicationContextRunner context = new ApplicationContextRunner()
		.withConfiguration(UserConfigurations.of(HandlingConfiguration.class));

	@Test
	void acceptsATimeoutShorterThanTheWaitBeforeRecovery() {
		HandlingProperties properties = new HandlingProperties(Duration.ofSeconds(30), Duration.ofMinutes(5));

		assertThat(properties.modelTimeout()).isEqualTo(Duration.ofSeconds(30));
		assertThat(properties.recoverAfter()).isEqualTo(Duration.ofMinutes(5));
	}

	@Test
	void refusesATimeoutThatIsNotShorter() {
		assertThatIllegalArgumentException()
			.isThrownBy(() -> new HandlingProperties(Duration.ofMinutes(5), Duration.ofMinutes(5)))
			.withMessageContaining("must be shorter");
		assertThatIllegalArgumentException()
			.isThrownBy(() -> new HandlingProperties(Duration.ofMinutes(6), Duration.ofMinutes(5)));
	}

	@Test
	void refusesMissingOrNonPositiveDurations() {
		assertThatIllegalArgumentException().isThrownBy(() -> new HandlingProperties(null, Duration.ofMinutes(5)));
		assertThatIllegalArgumentException()
			.isThrownBy(() -> new HandlingProperties(Duration.ZERO, Duration.ofMinutes(5)));
		assertThatIllegalArgumentException()
			.isThrownBy(() -> new HandlingProperties(Duration.ofSeconds(-1), Duration.ofMinutes(5)));
	}

	@Test
	void startsWithTheDurationsConfigured() {
		this.context
			.withPropertyValues("order-intake.handling.model-timeout=20s", "order-intake.handling.recover-after=2m")
			.run(started -> assertThat(started.getBean(HandlingProperties.class).recoverAfter())
				.isEqualTo(Duration.ofMinutes(2)));
	}

	@Test
	void doesNotStartWhenTheTimeoutIsNotShorter() {
		this.context
			.withPropertyValues("order-intake.handling.model-timeout=10m", "order-intake.handling.recover-after=5m")
			.run(started -> assertThat(started).hasFailed()
				.getFailure()
				.rootCause()
				.hasMessageContaining("must be shorter"));
	}

	@Test
	void doesNotStartWithoutTheDurations() {
		this.context.run(started -> assertThat(started).hasFailed());
	}

}
