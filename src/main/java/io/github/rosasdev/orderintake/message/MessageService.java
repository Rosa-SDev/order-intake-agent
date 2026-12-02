package io.github.rosasdev.orderintake.message;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import io.github.rosasdev.orderintake.customer.Customer;
import io.github.rosasdev.orderintake.customer.CustomerRepository;
import io.github.rosasdev.orderintake.intake.Intent;
import io.github.rosasdev.orderintake.intake.OrderDraft;
import io.github.rosasdev.orderintake.reservation.Reservation;
import io.github.rosasdev.orderintake.reservation.ReservationService;
import io.github.rosasdev.orderintake.reservation.ReservationStatus;
import io.github.rosasdev.orderintake.shared.ResourceNotFoundException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stores messages and what became of them. Each step is its own short transaction, because
 * a model is consulted between them.
 */
@Service
@Transactional
public class MessageService {

	private final InboundMessageRepository messages;

	private final CustomerRepository customers;

	private final ReservationService reservations;

	private final Clock clock;

	public MessageService(InboundMessageRepository messages, CustomerRepository customers,
			ReservationService reservations, Clock clock) {
		this.messages = messages;
		this.customers = customers;
		this.reservations = reservations;
		this.clock = clock;
	}

	public InboundMessage receive(Long customerId, String text) {
		return receive(customerId, text, null);
	}

	/**
	 * Stores a new message. Two requests with the same {@code externalId} at once can both
	 * get here; the database keeps one, and the other fails with a
	 * {@link org.springframework.dao.DataIntegrityViolationException}.
	 */
	public InboundMessage receive(Long customerId, String text, String externalId) {
		Customer customer = this.customers.findById(customerId)
				.orElseThrow(() -> new ResourceNotFoundException("customer", customerId));
		return this.messages.save(new InboundMessage(customer, text, externalId, this.clock.instant()));
	}

	/** The message the sender identified this way, if it was received before. */
	@Transactional(readOnly = true)
	public Optional<InboundMessage> findByExternalId(String externalId) {
		return (externalId == null) ? Optional.empty() : this.messages.findByExternalId(externalId.strip());
	}

	/**
	 * Takes a message for one attempt at handling it. False when it is no longer the version
	 * the caller read, is no longer {@code RECEIVED}, or has used up its attempts: then
	 * someone else has it, or nobody should.
	 */
	public boolean startAttempt(Long messageId, long version) {
		return this.messages.startAttempt(messageId, version, MessageStatus.RECEIVED,
				InboundMessage.MAX_HANDLING_ATTEMPTS, this.clock.instant()) == 1;
	}

	/**
	 * Messages still {@code RECEIVED} and not resolved whose last attempt started before the
	 * given time. One the owner resolved is hers, even if nothing handled it.
	 */
	@Transactional(readOnly = true)
	public List<InboundMessage> findInterrupted(Instant lastAttemptBefore) {
		return this.messages.findByStatusAndResolvedAtIsNullAndLastAttemptAtBeforeOrderByReceivedAtAscIdAsc(
				MessageStatus.RECEIVED, lastAttemptBefore);
	}

	/**
	 * Leaves to the owner a message whose attempts ran out. False if it changed since the
	 * caller read it; a change committed meanwhile makes this fail with an optimistic lock.
	 */
	public boolean giveUp(Long messageId, long version) {
		InboundMessage message = require(messageId);
		if (message.getVersion() != version) {
			return false;
		}
		message.handlingFailed();
		return true;
	}

	public void understoodAs(Long messageId, Intent intent, boolean creditRequested) {
		require(messageId).understoodAs(intent, creditRequested);
	}

	/**
	 * Turns a message into a draft reservation. The reservation and the link to its message
	 * are written together, so no draft can exist without the message it came from.
	 */
	public void draft(Long messageId, OrderDraft order) {
		if (!order.isReadyToReserve()) {
			throw new IllegalArgumentException("an order with issues cannot be drafted: " + order.issues());
		}
		InboundMessage message = require(messageId);
		Reservation reservation = this.reservations.createDraftForAgent(order.productId(),
				message.getCustomer().getId(), order.quantity(), order.fulfillment(), order.location(),
				order.timeWindow(), order.paymentMethod());
		message.drafted(reservation);
	}

	public void answer(Long messageId, String reply) {
		require(messageId).answered(reply);
	}

	public void askCustomer(Long messageId, String question) {
		require(messageId).askCustomer(question);
	}

	public void clarify(Long messageId, String answer) {
		require(messageId).clarify(answer, this.clock.instant());
	}

	public void retry(Long messageId) {
		require(messageId).retry(this.clock.instant());
	}

	public void leaveToOwner(Long messageId, ReviewReason reason) {
		require(messageId).leaveToOwner(reason);
	}

	public InboundMessage resolve(Long messageId) {
		InboundMessage message = require(messageId);
		message.resolve(this.clock.instant());
		return message;
	}

	@Transactional(readOnly = true)
	public InboundMessage find(Long messageId) {
		return require(messageId);
	}

	@Transactional(readOnly = true)
	public List<InboundMessage> findAll() {
		return this.messages.findAllByOrderById();
	}

	/** The owner's inbox, oldest first: every message that still needs a person. */
	@Transactional(readOnly = true)
	public List<InboundMessage> findOpen() {
		return this.messages.findByResolvedAtIsNullOrderById().stream().filter(InboundMessage::isOpen).toList();
	}

	/**
	 * The drafts waiting for the owner, each with the message it came from. A draft the
	 * owner created by hand has none.
	 */
	@Transactional(readOnly = true)
	public List<PendingDraft> findPendingDrafts() {
		List<Reservation> drafts = this.reservations.findByStatus(ReservationStatus.DRAFT);
		Map<Long, InboundMessage> byReservation = this.messages
				.findByReservationIdIn(drafts.stream().map(Reservation::getId).toList())
				.stream()
				.collect(Collectors.toMap(message -> message.getReservation().getId(), Function.identity()));
		return drafts.stream().map(draft -> new PendingDraft(draft, byReservation.get(draft.getId()))).toList();
	}

	private InboundMessage require(Long messageId) {
		return this.messages.findById(messageId)
				.orElseThrow(() -> new ResourceNotFoundException("message", messageId));
	}

	/** A draft and the message it came from, or null when no message asked for it. */
	public record PendingDraft(Reservation reservation, InboundMessage message) {
	}

}
