package io.github.rosasdev.orderintake.reservation;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

import io.github.rosasdev.orderintake.batch.Batch;
import io.github.rosasdev.orderintake.batch.BatchRepository;
import io.github.rosasdev.orderintake.customer.Customer;
import io.github.rosasdev.orderintake.customer.CustomerRepository;
import io.github.rosasdev.orderintake.reservation.ReservationEvent.Type;
import io.github.rosasdev.orderintake.shared.DomainRuleViolationException;
import io.github.rosasdev.orderintake.shared.ResourceNotFoundException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The rules that need more than one reservation to answer.
 *
 * <p>Everything a single reservation can decide on its own lives in {@link Reservation};
 * this class owns what it cannot see: whether the batch is still sellable today, how many
 * units other reservations already hold, and therefore whether a new draft would oversell
 * the batch.
 *
 * <p>Every reservation is created as a {@code DRAFT} and nothing here confirms one
 * automatically, per ADR-0002. Every change is recorded with the actor behind it, in the
 * same transaction, so a change without its record cannot exist.
 */
@Service
@Transactional
public class ReservationService {

	private final ReservationRepository reservations;

	private final BatchRepository batches;

	private final CustomerRepository customers;

	private final ReservationEventRepository events;

	private final Clock clock;

	public ReservationService(ReservationRepository reservations, BatchRepository batches,
			CustomerRepository customers, ReservationEventRepository events, Clock clock) {
		this.reservations = reservations;
		this.batches = batches;
		this.customers = customers;
		this.events = events;
		this.clock = clock;
	}

	/**
	 * Holds units of a batch for a customer, as a draft awaiting the owner's approval.
	 *
	 * <p>Enforces business rule 3, which a reservation cannot check for itself because it
	 * needs today's date and the product behind the batch, and business rule 2, which
	 * needs every other reservation on the batch.
	 *
	 * @throws DomainRuleViolationException if the product was discontinued, the batch is no
	 * longer sellable, or the request exceeds what is available
	 */
	public Reservation createDraft(Long batchId, Long customerId, int quantity) {
		Reservation reservation = hold(batchId, customerId, quantity);
		record(reservation, Type.CREATED, Actor.OWNER);
		return reservation;
	}

	/**
	 * Holds units for a customer on behalf of the agent, which names a product because a
	 * message never names a batch. The one operation the agent has: the draft is unpaid, and
	 * there is no parameter to say otherwise.
	 *
	 * <p>Takes the batch that expires first among those sellable today with enough units,
	 * so that older cookies are sold before newer ones. An order is never split across
	 * batches, because a reservation belongs to one.
	 *
	 * @param fulfillment how the handover happens, or null while unknown, in which case the
	 * place and time cannot be recorded yet
	 * @throws DomainRuleViolationException if no single batch can cover the quantity
	 */
	public Reservation createDraftForAgent(Long productId, Long customerId, int quantity, Fulfillment fulfillment,
			String location, String timeWindow, PaymentMethod paymentMethod) {
		LocalDate today = today();
		Batch batch = this.batches.findByProductId(productId).stream()
				.filter(candidate -> !candidate.isExpiredOn(today))
				.filter(candidate -> availableUnits(candidate) >= quantity)
				.min(Comparator.comparing(Batch::getSellableUntil).thenComparing(Batch::getId))
				.orElseThrow(() -> new DomainRuleViolationException(
						"no batch of product " + productId + " has " + quantity + " units available"));
		Reservation reservation = hold(batch.getId(), customerId, quantity);
		if (fulfillment != null) {
			reservation.arrangeFulfillment(fulfillment, location, timeWindow);
		}
		reservation.updatePayment(paymentMethod, PaymentStatus.PENDING);
		record(reservation, Type.CREATED, Actor.AGENT);
		return reservation;
	}

	private Reservation hold(Long batchId, Long customerId, int quantity) {
		Batch batch = this.batches.findForStockHoldById(batchId)
				.orElseThrow(() -> new ResourceNotFoundException("batch", batchId));
		Customer customer = this.customers.findById(customerId)
				.orElseThrow(() -> new ResourceNotFoundException("customer", customerId));

		if (!batch.getProduct().isActive()) {
			throw new DomainRuleViolationException(
					"product " + batch.getProduct().getName() + " is discontinued, so its batches cannot be reserved");
		}
		LocalDate today = today();
		if (batch.isExpiredOn(today)) {
			throw new DomainRuleViolationException(
					"batch " + batchId + " was sellable until " + batch.getSellableUntil() + ", so it cannot be reserved on " + today);
		}
		int available = availableUnits(batch);
		if (quantity > available) {
			throw new DomainRuleViolationException(
					"cannot reserve " + quantity + " units of batch " + batchId + " because only " + available
							+ " are available");
		}
		return this.reservations.save(new Reservation(batch, customer, quantity, this.clock.instant()));
	}

	/** The owner approves a draft. The units stay held, so availability does not change. */
	public Reservation confirm(Long reservationId) {
		Reservation reservation = require(reservationId);
		reservation.confirm();
		record(reservation, Type.CONFIRMED, Actor.OWNER);
		return reservation;
	}

	/** The owner rejects a draft and its units go back to the batch. */
	public Reservation reject(Long reservationId) {
		Reservation reservation = require(reservationId);
		reservation.reject();
		record(reservation, Type.REJECTED, Actor.OWNER);
		return reservation;
	}

	/** The cookies change hands; the units move from held to delivered. */
	public Reservation deliver(Long reservationId) {
		Reservation reservation = require(reservationId);
		reservation.deliver();
		record(reservation, Type.DELIVERED, Actor.OWNER);
		return reservation;
	}

	/** The customer cancels and the units go back to the batch. */
	public Reservation release(Long reservationId) {
		Reservation reservation = require(reservationId);
		reservation.release();
		record(reservation, Type.RELEASED, Actor.OWNER);
		return reservation;
	}

	public Reservation arrangeFulfillment(Long reservationId, Fulfillment fulfillment, String location,
			String timeWindow) {
		Reservation reservation = require(reservationId);
		reservation.arrangeFulfillment(fulfillment, location, timeWindow);
		record(reservation, Type.FULFILLMENT_ARRANGED, Actor.OWNER);
		return reservation;
	}

	public Reservation updatePayment(Long reservationId, PaymentMethod method, PaymentStatus status) {
		Reservation reservation = require(reservationId);
		reservation.updatePayment(method, status);
		record(reservation, Type.PAYMENT_UPDATED, Actor.OWNER);
		return reservation;
	}

	@Transactional(readOnly = true)
	public Reservation find(Long reservationId) {
		return require(reservationId);
	}

	/** Everything that happened to a reservation, oldest first. */
	@Transactional(readOnly = true)
	public List<ReservationEvent> history(Long reservationId) {
		require(reservationId);
		return this.events.findByReservationIdOrderById(reservationId);
	}

	@Transactional(readOnly = true)
	public List<Reservation> findAll() {
		return this.reservations.findAll();
	}

	@Transactional(readOnly = true)
	public List<Reservation> findByStatus(ReservationStatus status) {
		return this.reservations.findByStatus(status);
	}

	/** Units of a product that can be promised today, over every batch still sellable. */
	@Transactional(readOnly = true)
	public int sellableUnits(Long productId) {
		LocalDate today = today();
		return this.batches.findByProductId(productId).stream()
				.filter(batch -> !batch.isExpiredOn(today))
				.mapToInt(this::availableUnits)
				.sum();
	}

	/**
	 * Units of the batch nobody has been promised yet, per business rule 1.
	 *
	 * <p>The held and delivered totals come from the reservations themselves, so there is
	 * no second copy of the count that could drift from them.
	 */
	int availableUnits(Batch batch) {
		return batch.available(heldUnits(batch.getId()), deliveredUnits(batch.getId()));
	}

	private int heldUnits(Long batchId) {
		return this.reservations.sumQuantityByBatch(batchId, ReservationStatus.holdingStock());
	}

	private int deliveredUnits(Long batchId) {
		return this.reservations.sumQuantityByBatch(batchId, Set.of(ReservationStatus.DELIVERED));
	}

	/**
	 * Mutating a loaded entity inside the transaction is enough: JPA writes the change on
	 * flush, so no explicit save is needed.
	 */
	private Reservation require(Long reservationId) {
		return this.reservations.findById(reservationId)
				.orElseThrow(() -> new ResourceNotFoundException("reservation", reservationId));
	}

	private void record(Reservation reservation, Type type, Actor actor) {
		this.events.save(new ReservationEvent(reservation, type, actor, this.clock.instant()));
	}

	private LocalDate today() {
		return LocalDate.now(this.clock);
	}

}
