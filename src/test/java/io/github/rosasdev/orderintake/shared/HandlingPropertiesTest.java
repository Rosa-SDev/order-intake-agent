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
		HandlingProperties properties = new HandlingProperties(Duration.ofSeconds(30), Duration.ofMinutes(5),
				Duration.ofMinutes(1));

		assertThat(properties.modelTimeout()).isEqualTo(Duration.ofSeconds(30));
		assertThat(properties.recoverAfter()).isEqualTo(Duration.ofMinutes(5));
		assertThat(properties.sweepEvery()).isEqualTo(Duration.ofMinutes(1));
	}

	@Test
	void refusesATimeoutThatIsNotShorter() {
		assertThatIllegalArgumentException().isThrownBy(() -> withTimeout(Duration.ofMinutes(5)))
			.withMessageContaining("must be shorter");
		assertThatIllegalArgumentException().isThrownBy(() -> withTimeout(Duration.ofMinutes(6)));
	}

	@Test
	void refusesMissingOrNonPositiveDurations() {
		assertThatIllegalArgumentException().isThrownBy(() -> withTimeout(null));
		assertThatIllegalArgumentException().isThrownBy(() -> withTimeout(Duration.ZERO));
		assertThatIllegalArgumentException().isThrownBy(() -> withTimeout(Duration.ofSeconds(-1)));
		assertThatIllegalArgumentException()
			.isThrownBy(() -> new HandlingProperties(Duration.ofSeconds(30), null, Duration.ofMinutes(1)));
		assertThatIllegalArgumentException()
			.isThrownBy(() -> new HandlingProperties(Duration.ofSeconds(30), Duration.ofMinutes(5), Duration.ZERO));
	}

	/** With five minutes before recovery and a sweep every minute. */
	private static HandlingProperties withTimeout(Duration modelTimeout) {
		return new HandlingProperties(modelTimeout, Duration.ofMinutes(5), Duration.ofMinutes(1));
	}

	@Test
	void startsWithTheDurationsConfigured() {
		this.context
			.withPropertyValues("order-intake.handling.model-timeout=20s", "order-intake.handling.recover-after=2m",
					"order-intake.handling.sweep-every=30s")
			.run(started -> assertThat(started.getBean(HandlingProperties.class).recoverAfter())
				.isEqualTo(Duration.ofMinutes(2)));
	}

	@Test
	void doesNotStartWhenTheTimeoutIsNotShorter() {
		this.context
			.withPropertyValues("order-intake.handling.model-timeout=10m", "order-intake.handling.recover-after=5m",
					"order-intake.handling.sweep-every=30s")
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
