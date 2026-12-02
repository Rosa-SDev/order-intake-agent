package io.github.rosasdev.orderintake.message;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.List;

import io.github.rosasdev.orderintake.intake.Intent;
import io.github.rosasdev.orderintake.message.MessageHandler.Receipt;
import io.github.rosasdev.orderintake.message.MessageService.PendingDraft;
import io.github.rosasdev.orderintake.reservation.Fulfillment;
import io.github.rosasdev.orderintake.reservation.PaymentMethod;
import io.github.rosasdev.orderintake.reservation.PaymentStatus;
import io.github.rosasdev.orderintake.reservation.Reservation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Customer messages, the owner's inbox and the drafts waiting for approval. */
@RestController
class MessageController {

	private final MessageService messages;

	private final MessageHandler handler;

	MessageController(MessageService messages, MessageHandler handler) {
		this.messages = messages;
		this.handler = handler;
	}

	/**
	 * Stores the message and handles it. Answers 201 whatever comes of it, even with no
	 * model: the message is stored, and its status says who has to act next.
	 *
	 * <p>A message with an {@code externalId} that was already received is not stored or
	 * handled again: the answer is 200 with the stored message, as it is now. The same
	 * {@code externalId} with another customer or text is a mistake, answered with 409.
	 */
	@PostMapping("/api/messages")
	ResponseEntity<MessageResponse> receive(@Valid @RequestBody ReceiveMessageRequest request) {
		Receipt receipt = this.handler.receive(request.customerId(), request.text(), request.externalId());
		MessageResponse body = MessageResponse.of(receipt.message());
		if (receipt.repeated()) {
			return ResponseEntity.ok(body);
		}
		return ResponseEntity.created(URI.create("/api/messages/" + body.id())).body(body);
	}

	/** What the customer answered when asked. 409 if the message is not waiting for it. */
	@PostMapping("/api/messages/{id}/clarifications")
	MessageResponse clarify(@PathVariable Long id, @Valid @RequestBody ClarifyRequest request) {
		return MessageResponse.of(this.handler.clarify(id, request.text()));
	}

	/** Lists every message, or only the open ones, which are the owner's inbox. */
	@GetMapping("/api/messages")
	List<MessageResponse> list(@RequestParam(defaultValue = "false") boolean open) {
		List<InboundMessage> found = open ? this.messages.findOpen() : this.messages.findAll();
		return found.stream().map(MessageResponse::of).toList();
	}

	@GetMapping("/api/messages/{id}")
	MessageResponse find(@PathVariable Long id) {
		return MessageResponse.of(this.messages.find(id));
	}

	/**
	 * The owner asks for another try at a message that no model answered, once the model is
	 * back. 409 for any other message: nothing else is tried again (ADR-0009).
	 */
	@PostMapping("/api/messages/{id}/retry")
	MessageResponse retry(@PathVariable Long id) {
		return MessageResponse.of(this.handler.retry(id));
	}

	/** The owner has dealt with it. 409 while it has a draft to confirm or reject. */
	@PostMapping("/api/messages/{id}/resolve")
	MessageResponse resolve(@PathVariable Long id) {
		return MessageResponse.of(this.messages.resolve(id));
	}

	/**
	 * The drafts to approve, each next to the customer's own words. Approving is
	 * {@code POST /api/reservations/{id}/confirm}, and {@code /reject} is the alternative.
	 */
	@GetMapping("/api/approvals")
	List<ApprovalResponse> approvals() {
		return this.messages.findPendingDrafts().stream().map(ApprovalResponse::of).toList();
	}

	/** {@code externalId} is optional; a channel uses its own message identifier. */
	record ReceiveMessageRequest(@NotNull Long customerId,
			@NotBlank @Size(max = InboundMessage.MAX_LENGTH) String text,
			@Pattern(regexp = "(?s).*\\S.*", message = "must not be blank")
			@Size(max = InboundMessage.MAX_EXTERNAL_ID_LENGTH) String externalId) {
	}

	record ClarifyRequest(@NotBlank @Size(max = InboundMessage.MAX_LENGTH) String text) {
	}

	record MessageResponse(Long id, Long customerId, String customerAlias, String externalId, String text,
			String clarifications, MessageStatus status, boolean open, Intent intent, boolean creditRequested,
			String suggestedReply, ReviewReason reviewReason, Long reservationId, Instant receivedAt,
			Instant resolvedAt) {

		static MessageResponse of(InboundMessage message) {
			return new MessageResponse(message.getId(), message.getCustomer().getId(), message.getCustomer().getAlias(),
					message.getExternalId(), message.getText(), message.getClarifications(), message.getStatus(),
					message.isOpen(), message.getIntent(), message.isCreditRequested(), message.getSuggestedReply(),
					message.getReviewReason(),
					(message.getReservation() == null) ? null : message.getReservation().getId(),
					message.getReceivedAt(), message.getResolvedAt());
		}

	}

	/** {@code originalMessage} is null for a draft the owner created by hand. */
	record ApprovalResponse(Long reservationId, Long customerId, String customerAlias, Long batchId, int quantity,
			BigDecimal unitPrice, BigDecimal total, Fulfillment fulfillment, String location, String timeWindow,
			PaymentMethod paymentMethod, PaymentStatus paymentStatus, OriginalMessage originalMessage) {

		static ApprovalResponse of(PendingDraft pending) {
			Reservation draft = pending.reservation();
			return new ApprovalResponse(draft.getId(), draft.getCustomer().getId(), draft.getCustomer().getAlias(),
					draft.getBatch().getId(), draft.getQuantity(), draft.getUnitPriceAtReservation(), draft.total(),
					draft.getFulfillment(), draft.getLocation(), draft.getTimeWindow(), draft.getPaymentMethod(),
					draft.getPaymentStatus(), OriginalMessage.of(pending.message()));
		}

	}

	record OriginalMessage(Long id, String text, String clarifications, boolean creditRequested, Instant receivedAt) {

		static OriginalMessage of(InboundMessage message) {
			return (message == null) ? null
					: new OriginalMessage(message.getId(), message.getText(), message.getClarifications(),
							message.isCreditRequested(), message.getReceivedAt());
		}

	}

}
