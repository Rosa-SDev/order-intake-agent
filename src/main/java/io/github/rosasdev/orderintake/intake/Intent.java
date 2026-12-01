package io.github.rosasdev.orderintake.intake;

/**
 * What a customer message is for, taken from the message table in
 * {@code docs/00-discovery.md}.
 *
 * <p>Reserving for delivery, on credit, with a payment notice or beyond the stock are all
 * {@link #RESERVE}: they ask for the same thing and differ only in details, which have
 * their own fields, or in stock, which the model knows nothing about.
 */
public enum Intent {

	/** Asks whether there are cookies. */
	AVAILABILITY,

	/** Asks what they cost. */
	PRICE,

	/** Asks about a flavor. */
	PRODUCT_QUESTION,

	/** Asks to hold or bring cookies. */
	RESERVE,

	/** Moves or modifies an existing reservation. */
	CHANGE,

	/** Gives up an existing reservation without asking for another. */
	CANCEL,

	/** Comes to collect an existing reservation. */
	PICKUP,

	/** Says a payment was made, outside of a new reservation. */
	PAYMENT_NOTICE,

	/** Asks where or when the owner can be found. */
	LOGISTICS,

	/** Anything else. */
	OTHER

}
