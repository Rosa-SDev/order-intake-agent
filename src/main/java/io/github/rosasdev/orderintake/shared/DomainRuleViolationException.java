package io.github.rosasdev.orderintake.shared;

/**
 * Thrown when a business rule rejects an operation whose arguments are well formed: the
 * request makes sense, but the current state does not allow it, such as writing off units
 * of a batch that is still sellable.
 *
 * <p>Malformed arguments throw {@link IllegalArgumentException} instead. The distinction
 * matters because the two map to different HTTP statuses once the REST layer exists.
 */
public class DomainRuleViolationException extends RuntimeException {

	public DomainRuleViolationException(String message) {
		super(message);
	}

}
