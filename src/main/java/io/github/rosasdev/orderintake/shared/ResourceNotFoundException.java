package io.github.rosasdev.orderintake.shared;

/**
 * Thrown when an operation names something that does not exist.
 *
 * <p>Separate from {@link DomainRuleViolationException}: asking about a batch that is not
 * there is not a business rule being broken, and the two map to different HTTP statuses.
 */
public class ResourceNotFoundException extends RuntimeException {

	public ResourceNotFoundException(String what, Object id) {
		super(what + " " + id + " does not exist");
	}

}
