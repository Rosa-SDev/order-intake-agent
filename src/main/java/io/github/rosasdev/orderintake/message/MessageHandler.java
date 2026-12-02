package io.github.rosasdev.orderintake.message;

/** Decides what becomes of a message. An interface so that messages do not know the agent. */
public interface MessageHandler {

	/**
	 * Stores a message and handles it, unless a message with the same {@code externalId} is
	 * already stored: then that one is returned, and nothing is stored or handled.
	 *
	 * @param externalId the sender's identifier for the message, or null if it gives none
	 */
	Receipt receive(Long customerId, String text, String externalId);

	/** Stores a message that has no identifier of its own and handles it. */
	default InboundMessage receive(Long customerId, String text) {
		return receive(customerId, text, null).message();
	}

	/** Adds the customer's answer to a message and handles it again. */
	InboundMessage clarify(Long messageId, String answer);

	/**
	 * Handles again, because the owner asked, a message that no model answered.
	 *
	 * @throws io.github.rosasdev.orderintake.shared.DomainRuleViolationException if it is
	 * not one
	 */
	InboundMessage retry(Long messageId);

	/**
	 * Handles again a message whose handling stopped halfway, if it is still the version
	 * that was read. Otherwise someone else took it, and it is returned as it is.
	 */
	InboundMessage resume(Long messageId, long version);

	/**
	 * A message as it is after receiving it.
	 *
	 * @param repeated whether it had been received before, so nothing was done this time
	 */
	record Receipt(InboundMessage message, boolean repeated) {
	}

}
