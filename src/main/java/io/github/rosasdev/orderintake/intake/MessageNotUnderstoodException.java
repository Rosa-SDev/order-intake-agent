package io.github.rosasdev.orderintake.intake;

/**
 * The model answered, but never with a valid interpretation. Nothing is guessed from a
 * malformed answer; a person has to read the message.
 */
public class MessageNotUnderstoodException extends RuntimeException {

	public MessageNotUnderstoodException(String message) {
		super(message);
	}

	public MessageNotUnderstoodException(String message, Throwable cause) {
		super(message, cause);
	}

}
