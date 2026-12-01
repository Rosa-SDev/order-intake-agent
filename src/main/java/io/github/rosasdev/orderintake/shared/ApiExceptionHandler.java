package io.github.rosasdev.orderintake.shared;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

/**
 * Turns the two kinds of failure the domain distinguishes into the two HTTP statuses that
 * mean the same things.
 *
 * <ul>
 * <li><b>400</b> — the request itself is wrong: a missing field, a negative quantity, a
 * price with cents, an enum value that does not exist. Resending it unchanged cannot work.
 * <li><b>409</b> — the request is well formed but the current state does not allow it: the
 * batch is sold out, the draft was already rejected, the reservation was already paid.
 * The same request might succeed later, or after something else changes.
 * <li><b>404</b> — the request names something that does not exist.
 * </ul>
 *
 * <p>Responses use {@code ProblemDetail} (RFC 9457) rather than a hand-rolled error shape,
 * so clients get a documented media type instead of one invented here.
 */
@RestControllerAdvice
class ApiExceptionHandler {

	@ExceptionHandler(ResourceNotFoundException.class)
	ProblemDetail onNotFound(ResourceNotFoundException ex) {
		return problem(HttpStatus.NOT_FOUND, "Not found", ex.getMessage());
	}

	/**
	 * A business rule said no. Mapped to 409 rather than 400 because nothing is wrong with
	 * the request: it is the state of the batch, the reservation or the payment that
	 * refuses it.
	 */
	@ExceptionHandler(DomainRuleViolationException.class)
	ProblemDetail onRuleViolation(DomainRuleViolationException ex) {
		return problem(HttpStatus.CONFLICT, "Business rule violated", ex.getMessage());
	}

	/**
	 * Two people reached for the same last unit. The caller did nothing wrong and can
	 * retry, so this is a conflict and not a server error.
	 */
	@ExceptionHandler(OptimisticLockingFailureException.class)
	ProblemDetail onConcurrentChange(OptimisticLockingFailureException ex) {
		return problem(HttpStatus.CONFLICT, "Concurrent change",
				"the batch was changed by someone else at the same time; read the availability again and retry");
	}

	/** Guards the entities enforce themselves, such as a price that is not whole pesos. */
	@ExceptionHandler(IllegalArgumentException.class)
	ProblemDetail onIllegalArgument(IllegalArgumentException ex) {
		return problem(HttpStatus.BAD_REQUEST, "Invalid request", ex.getMessage());
	}

	/** Bean Validation on a request body. Reports every field at once, not just the first. */
	@ExceptionHandler(MethodArgumentNotValidException.class)
	ProblemDetail onInvalidBody(MethodArgumentNotValidException ex) {
		Map<String, String> errors = new LinkedHashMap<>();
		for (FieldError error : ex.getBindingResult().getFieldErrors()) {
			errors.putIfAbsent(error.getField(), error.getDefaultMessage());
		}
		ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "Invalid request",
				"the request body failed validation");
		problem.setProperty("errors", errors);
		return problem;
	}

	@ExceptionHandler(HandlerMethodValidationException.class)
	ProblemDetail onInvalidParameter(HandlerMethodValidationException ex) {
		return problem(HttpStatus.BAD_REQUEST, "Invalid request", "a request parameter failed validation");
	}

	/**
	 * Unparseable JSON, or a value Jackson cannot turn into the target type, such as an
	 * unknown enum constant or a date that is not a date.
	 */
	@ExceptionHandler(HttpMessageNotReadableException.class)
	ProblemDetail onUnreadableBody(HttpMessageNotReadableException ex) {
		return problem(HttpStatus.BAD_REQUEST, "Invalid request", "the request body could not be read");
	}

	private static ProblemDetail problem(HttpStatus status, String title, String detail) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
		problem.setTitle(title);
		return problem;
	}

}
