package io.github.rosasdev.orderintake.message;

/** Decides what becomes of a message. An interface so that messages do not know the agent. */
public interface MessageHandler {

	/** Stores a message and handles it. */
	InboundMessage receive(Long customerId, String text);

	/** Adds the customer's answer to a message and handles it again. */
	InboundMessage clarify(Long messageId, String answer);

}
