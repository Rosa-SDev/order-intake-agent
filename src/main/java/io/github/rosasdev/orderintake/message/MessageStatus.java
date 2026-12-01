package io.github.rosasdev.orderintake.message;

/**
 * What became of a customer message. None of these takes it out of the owner's inbox: see
 * {@link InboundMessage#isOpen()}.
 */
public enum MessageStatus {

	/** Stored and not handled yet, or interrupted while being handled. */
	RECEIVED,

	/** Became a draft reservation that waits for approval. */
	DRAFTED,

	/** The customer has to complete the order before it can be drafted. */
	AWAITING_CUSTOMER,

	/** A question with an answer ready to send. */
	ANSWERED,

	/** Only a person can handle it. */
	NEEDS_OWNER

}
