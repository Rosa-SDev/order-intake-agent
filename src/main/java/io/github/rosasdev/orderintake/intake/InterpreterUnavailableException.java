package io.github.rosasdev.orderintake.intake;

/**
 * There is no model to ask, or it could not be reached. Unlike
 * {@link MessageNotUnderstoodException}, this says nothing about the message, so the same
 * one may work later.
 */
public class InterpreterUnavailableException extends RuntimeException {

	public InterpreterUnavailableException(String message) {
		super(message);
	}

	public InterpreterUnavailableException(String message, Throwable cause) {
		super(message, cause);
	}

}
