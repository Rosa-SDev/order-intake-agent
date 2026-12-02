package io.github.rosasdev.orderintake.message;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import io.github.rosasdev.orderintake.shared.HandlingProperties;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Component;

/**
 * Handles again the messages whose handling stopped halfway, so that none is forgotten
 * (ADR-0009). The database is the queue: a message still {@code RECEIVED} long after its
 * last attempt started is no longer in anyone's hands.
 *
 * <p>Each message is taken with a conditional update on its version, so a message that a
 * request or another sweep took in the meantime is left alone. One whose attempts ran out
 * goes to the owner instead of being tried forever.
 */
@Component
public class InterruptedMessageSweep {

	private static final Logger log = LoggerFactory.getLogger(InterruptedMessageSweep.class);

	private final MessageService messages;

	private final MessageHandler handler;

	private final Duration recoverAfter;

	private final Clock clock;

	public InterruptedMessageSweep(MessageService messages, MessageHandler handler, HandlingProperties properties,
			Clock clock) {
		this.messages = messages;
		this.handler = handler;
		this.recoverAfter = properties.recoverAfter();
		this.clock = clock;
	}

	/** Looks once, oldest message first. One message that fails does not stop the rest. */
	public void sweep() {
		Instant lastAttemptBefore = this.clock.instant().minus(this.recoverAfter);
		for (InboundMessage message : this.messages.findInterrupted(lastAttemptBefore)) {
			try {
				recover(message);
			}
			catch (OptimisticLockingFailureException ex) {
				log.info("message {} changed while it was being recovered; left as it is", message.getId());
			}
			catch (RuntimeException ex) {
				log.warn("message {} failed again on attempt {}", message.getId(), message.getHandlingAttempts() + 1,
						ex);
			}
		}
	}

	private void recover(InboundMessage message) {
		if (!message.hasAttemptsLeft()) {
			if (this.messages.giveUp(message.getId(), message.getVersion())) {
				log.warn("message {} went to the owner after {} attempts", message.getId(),
						message.getHandlingAttempts());
			}
			return;
		}
		log.info("message {} was interrupted; handling it again", message.getId());
		this.handler.resume(message.getId(), message.getVersion());
	}

}
