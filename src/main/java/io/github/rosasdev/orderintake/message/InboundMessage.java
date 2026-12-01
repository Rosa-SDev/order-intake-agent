package io.github.rosasdev.orderintake.message;

import java.time.Instant;

import io.github.rosasdev.orderintake.customer.Customer;
import io.github.rosasdev.orderintake.intake.Intent;
import io.github.rosasdev.orderintake.reservation.Reservation;
import io.github.rosasdev.orderintake.reservation.ReservationStatus;
import io.github.rosasdev.orderintake.shared.DomainRuleViolationException;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * A message exactly as the customer wrote it, and what became of it.
 *
 * <p>Every message stays open until a person has dealt with it, whatever the model made of
 * it. A misread order looks like a question or like nothing at all, so what was not read as
 * an order must reach the owner just as much as what was.
 */
@Entity
@Table(name = "inbound_message")
public class InboundMessage {

	/** The text and every clarification together, which is what the interpreter accepts. */
	public static final int MAX_LENGTH = 1000;

	/** How many times a customer is asked before a person takes over. */
	static final int MAX_CLARIFICATION_ROUNDS = 2;

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "customer_id", nullable = false, updatable = false)
	private Customer customer;

	@Column(nullable = false, updatable = false, length = MAX_LENGTH)
	private String text;

	@Column(length = MAX_LENGTH)
	private String clarifications;

	@Column(name = "clarification_rounds", nullable = false)
	private int clarificationRounds;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 24)
	private MessageStatus status;

	@Enumerated(EnumType.STRING)
	@Column(length = 24)
	private Intent intent;

	@Column(name = "credit_requested", nullable = false)
	private boolean creditRequested;

	@Column(name = "suggested_reply", length = 2000)
	private String suggestedReply;

	@Enumerated(EnumType.STRING)
	@Column(name = "review_reason", length = 32)
	private ReviewReason reviewReason;

	@OneToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "reservation_id")
	private Reservation reservation;

	@Column(name = "received_at", nullable = false, updatable = false)
	private Instant receivedAt;

	@Column(name = "resolved_at")
	private Instant resolvedAt;

	/** Two answers to the same question must not both be handled. */
	@Version
	private long version;

	protected InboundMessage() {
		// for Hibernate
	}

	public InboundMessage(Customer customer, String text, Instant receivedAt) {
		if (customer == null) {
			throw new IllegalArgumentException("message must belong to a customer");
		}
		if (receivedAt == null) {
			throw new IllegalArgumentException("receivedAt must not be null");
		}
		this.customer = customer;
		this.text = requireText(text);
		requireLength(this.text);
		this.status = MessageStatus.RECEIVED;
		this.receivedAt = receivedAt;
	}

	/** Records how the message was read, without deciding what to do about it. */
	public void understoodAs(Intent intent, boolean creditRequested) {
		requireStatus(MessageStatus.RECEIVED, "interpreted");
		this.intent = intent;
		this.creditRequested = creditRequested;
	}

	public void drafted(Reservation reservation) {
		requireStatus(MessageStatus.RECEIVED, "drafted");
		if (reservation == null) {
			throw new IllegalArgumentException("a drafted message must have a reservation");
		}
		this.reservation = reservation;
		this.status = MessageStatus.DRAFTED;
	}

	public void answered(String reply) {
		requireStatus(MessageStatus.RECEIVED, "answered");
		this.suggestedReply = requireText(reply);
		this.status = MessageStatus.ANSWERED;
	}

	/** Asks the customer, unless they were already asked often enough. */
	public void askCustomer(String question) {
		requireStatus(MessageStatus.RECEIVED, "clarified");
		if (this.clarificationRounds >= MAX_CLARIFICATION_ROUNDS) {
			leaveToOwner(ReviewReason.STILL_INCOMPLETE);
			return;
		}
		this.clarificationRounds++;
		this.suggestedReply = requireText(question);
		this.status = MessageStatus.AWAITING_CUSTOMER;
	}

	/** The customer answered; the message goes back to be handled with the answer in it. */
	public void clarify(String answer) {
		if (this.resolvedAt != null) {
			throw new DomainRuleViolationException("the message was already resolved");
		}
		requireStatus(MessageStatus.AWAITING_CUSTOMER, "clarified by the customer");
		String added = requireText(answer);
		String all = (this.clarifications == null) ? added : this.clarifications + "\n" + added;
		requireLength(textWith(all));
		this.clarifications = all;
		this.suggestedReply = null;
		this.status = MessageStatus.RECEIVED;
	}

	public void leaveToOwner(ReviewReason reason) {
		requireStatus(MessageStatus.RECEIVED, "left to the owner");
		if (reason == null) {
			throw new IllegalArgumentException("reason must not be null");
		}
		this.suggestedReply = null;
		this.reviewReason = reason;
		this.status = MessageStatus.NEEDS_OWNER;
	}

	/**
	 * A person has dealt with it. Not a way out of approving a draft: that one closes when
	 * the reservation is confirmed or rejected, so that its stock is never left held.
	 */
	public void resolve(Instant when) {
		if (this.resolvedAt != null) {
			throw new DomainRuleViolationException("the message was already resolved");
		}
		if (this.reservation != null && this.reservation.getStatus() == ReservationStatus.DRAFT) {
			throw new DomainRuleViolationException("the message has a draft waiting: confirm or reject reservation "
					+ this.reservation.getId() + " instead");
		}
		this.resolvedAt = when;
	}

	/** Whether the owner still has something to do about it. */
	public boolean isOpen() {
		if (this.resolvedAt != null) {
			return false;
		}
		return this.reservation == null || this.reservation.getStatus() == ReservationStatus.DRAFT;
	}

	/** Everything the customer said, as it is interpreted. */
	public String fullText() {
		return textWith(this.clarifications);
	}

	private String textWith(String clarifications) {
		return (clarifications == null) ? this.text : this.text + "\nAclaración del cliente: " + clarifications;
	}

	private void requireStatus(MessageStatus expected, String operation) {
		if (this.status != expected) {
			throw new DomainRuleViolationException("a " + this.status + " message cannot be " + operation);
		}
	}

	private static String requireText(String text) {
		if (text == null || text.isBlank()) {
			throw new IllegalArgumentException("text must not be blank");
		}
		return text.strip();
	}

	private static void requireLength(String text) {
		if (text.length() > MAX_LENGTH) {
			throw new IllegalArgumentException(
					"message must be at most " + MAX_LENGTH + " characters, but was " + text.length());
		}
	}

	public Long getId() {
		return this.id;
	}

	public Customer getCustomer() {
		return this.customer;
	}

	public String getText() {
		return this.text;
	}

	public String getClarifications() {
		return this.clarifications;
	}

	public MessageStatus getStatus() {
		return this.status;
	}

	public Intent getIntent() {
		return this.intent;
	}

	public boolean isCreditRequested() {
		return this.creditRequested;
	}

	public String getSuggestedReply() {
		return this.suggestedReply;
	}

	public ReviewReason getReviewReason() {
		return this.reviewReason;
	}

	public Reservation getReservation() {
		return this.reservation;
	}

	public Instant getReceivedAt() {
		return this.receivedAt;
	}

	public Instant getResolvedAt() {
		return this.resolvedAt;
	}

}
