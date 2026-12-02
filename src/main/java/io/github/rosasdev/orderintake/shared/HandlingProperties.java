package io.github.rosasdev.orderintake.shared;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * How long handling a message may take, and when one that stopped is handled again
 * (ADR-0009).
 *
 * <p>The model has to give up before anyone takes the message over: otherwise a message that
 * is still being handled would be handled a second time. So the application does not start
 * unless the timeout is the shorter of the two.
 *
 * @param modelTimeout the longest the model may take, in all, while one message is handled:
 * every call, repeat and provider retry of that handling counts against it
 * @param recoverAfter how long after its last attempt started a message still
 * {@code RECEIVED} is taken as interrupted
 * @param sweepEvery how often interrupted messages are looked for
 */
@ConfigurationProperties("order-intake.handling")
public record HandlingProperties(Duration modelTimeout, Duration recoverAfter, Duration sweepEvery) {

	public HandlingProperties {
		requirePositive("model-timeout", modelTimeout);
		requirePositive("recover-after", recoverAfter);
		requirePositive("sweep-every", sweepEvery);
		if (modelTimeout.compareTo(recoverAfter) >= 0) {
			throw new IllegalArgumentException("order-intake.handling.model-timeout (" + modelTimeout
					+ ") must be shorter than order-intake.handling.recover-after (" + recoverAfter
					+ "), or a message still being handled would be handled again");
		}
	}

	private static void requirePositive(String name, Duration value) {
		if (value == null || value.isZero() || value.isNegative()) {
			throw new IllegalArgumentException("order-intake.handling." + name + " must be set and positive");
		}
	}

}
