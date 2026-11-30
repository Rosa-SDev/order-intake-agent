package io.github.rosasdev.orderintake.reservation;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;

import io.github.rosasdev.orderintake.batch.Batch;
import io.github.rosasdev.orderintake.customer.Customer;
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
import jakarta.persistence.Table;

/**
 * A promise of a number of units from one batch to one customer.
 *
 * <p>A reservation is always created as a {@link ReservationStatus#DRAFT}: only a person
 * moves it to {@code CONFIRMED}, because confirming commits the business. The legal
 * transitions live in {@link ReservationStatus}; this class turns them into named
 * operations and adds the preconditions each one needs.
 *
 * <p>The unit price is copied from the product when the reservation is created and never
 * changes afterwards, so a later price change cannot alter an existing total or debt. The
 * price is derived from the batch rather than passed in, so no caller can invent one.
 *
 * <p>Several fields start null on purpose. Most incoming messages are incomplete, carrying
 * no place, time or payment method, so the model has to be able to represent a reservation
 * that is still being arranged.
 */
@Entity
@Table(name = "reservation")
public class Reservation {

	private static final int MAX_TEXT_LENGTH = 120;

	/**
	 * Payment can only be recorded while a sale is happening or has happened. In
	 * {@code REJECTED} and {@code RELEASED} no sale took place, so there is no money to
	 * record and an entry there would only corrupt the debt report.
	 */
	private static final Set<ReservationStatus> PAYMENT_EDITABLE_IN = EnumSet.of(ReservationStatus.DRAFT,
			ReservationStatus.CONFIRMED, ReservationStatus.DELIVERED);

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "batch_id", nullable = false)
	private Batch batch;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "customer_id", nullable = false)
	private Customer customer;

	@Column(nullable = false)
	private int quantity;

	@Column(name = "unit_price_at_reservation", nullable = false, precision = 12, scale = 0)
	private BigDecimal unitPriceAtReservation;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private ReservationStatus status;

	@Enumerated(EnumType.STRING)
	@Column(length = 16)
	private Fulfillment fulfillment;

	@Column(length = MAX_TEXT_LENGTH)
	private String location;

	@Column(name = "time_window", length = MAX_TEXT_LENGTH)
	private String timeWindow;

	@Enumerated(EnumType.STRING)
	@Column(name = "payment_method", length = 16)
	private PaymentMethod paymentMethod;

	@Enumerated(EnumType.STRING)
	@Column(name = "payment_status", nullable = false, length = 16)
	private PaymentStatus paymentStatus;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	protected Reservation() {
		// for Hibernate
	}

	public Reservation(Batch batch, Customer customer, int quantity, Instant createdAt) {
		if (batch == null) {
			throw new IllegalArgumentException("reservation must belong to a batch");
		}
		if (customer == null) {
			throw new IllegalArgumentException("reservation must belong to a customer");
		}
		if (createdAt == null) {
			throw new IllegalArgumentException("createdAt must not be null");
		}
		if (quantity <= 0) {
			throw new IllegalArgumentException("quantity must be greater than zero, but was " + quantity);
		}
		this.batch = batch;
		this.customer = customer;
		this.quantity = quantity;
		this.unitPriceAtReservation = batch.getProduct().getUnitPrice();
		this.status = ReservationStatus.DRAFT;
		this.paymentStatus = PaymentStatus.PENDING;
		this.createdAt = createdAt;
	}

	/** The owner approves the draft, committing the business to it. */
	public void confirm() {
		transitionTo(ReservationStatus.CONFIRMED);
	}

	/**
	 * The owner rejects the draft; the held units go back to the batch.
	 *
	 * <p>A paid reservation cannot be rejected, for the same reason it cannot be released:
	 * the record would show money received for a sale that never happened, and payment can
	 * no longer be corrected once the reservation is rejected.
	 */
	public void reject() {
		requireTransitionTo(ReservationStatus.REJECTED);
		requireNotAlreadyPaid("rejected");
		this.status = ReservationStatus.REJECTED;
	}

	/**
	 * The cookies change hands. Requires that the fulfillment was arranged: a delivered
	 * reservation that does not say whether it was handed over or picked up is a hole in
	 * the record.
	 */
	public void deliver() {
		requireTransitionTo(ReservationStatus.DELIVERED);
		if (this.fulfillment == null) {
			throw new DomainRuleViolationException(
					"a reservation cannot be delivered before its fulfillment is arranged");
		}
		this.status = ReservationStatus.DELIVERED;
	}

	/**
	 * The customer cancels and the units go back to the batch.
	 *
	 * <p>A paid reservation cannot be released: the record would then show money received
	 * for a sale that never happened. The money has to be returned and the payment
	 * corrected first.
	 */
	public void release() {
		requireTransitionTo(ReservationStatus.RELEASED);
		requireNotAlreadyPaid("released");
		this.status = ReservationStatus.RELEASED;
	}

	/**
	 * Records where and when the handover happens, once it has been agreed in the chat.
	 */
	public void arrangeFulfillment(Fulfillment fulfillment, String location, String timeWindow) {
		if (fulfillment == null) {
			throw new IllegalArgumentException("fulfillment must not be null");
		}
		if (this.status.isTerminal()) {
			throw new DomainRuleViolationException(
					"fulfillment cannot be arranged on a " + this.status + " reservation");
		}
		this.fulfillment = fulfillment;
		this.location = optionalText(location, "location");
		this.timeWindow = optionalText(timeWindow, "timeWindow");
	}

	/**
	 * Records how the customer pays and where the money is.
	 *
	 * <p>Any value can replace any other while the reservation is in a state where a sale
	 * is happening, including correcting {@code PAID} back to {@code PENDING}: this field
	 * reflects what the owner verified by hand, and a mistake has to be fixable.
	 *
	 * @param method how the customer pays, or {@code null} while that is still unknown
	 * @param status where the money is, never {@code null}
	 */
	public void updatePayment(PaymentMethod method, PaymentStatus status) {
		if (status == null) {
			throw new IllegalArgumentException("payment status must not be null");
		}
		if (!PAYMENT_EDITABLE_IN.contains(this.status)) {
			throw new DomainRuleViolationException(
					"payment cannot be changed on a " + this.status + " reservation because no sale took place");
		}
		this.paymentMethod = method;
		this.paymentStatus = status;
	}

	/** What this reservation is worth, at the price frozen when it was created. */
	public BigDecimal total() {
		return this.unitPriceAtReservation.multiply(BigDecimal.valueOf(this.quantity));
	}

	/**
	 * Guards the two transitions that end a reservation without a sale. Neither may keep
	 * money that was already received, because {@link #updatePayment} is closed in both
	 * end states and the record would stay wrong with no way to fix it.
	 */
	private void requireNotAlreadyPaid(String operation) {
		if (this.paymentStatus == PaymentStatus.PAID) {
			throw new DomainRuleViolationException("a paid reservation cannot be " + operation
					+ ": refund the money and set the payment back to PENDING first");
		}
	}

	private void transitionTo(ReservationStatus next) {
		requireTransitionTo(next);
		this.status = next;
	}

	/**
	 * Checks the state graph without changing anything, so that an illegal transition is
	 * reported as such even when another precondition would also have failed, and so that
	 * a rejected transition never leaves a half-applied change behind.
	 */
	private void requireTransitionTo(ReservationStatus next) {
		if (!this.status.canTransitionTo(next)) {
			throw new DomainRuleViolationException("a " + this.status + " reservation cannot become " + next);
		}
	}

	private static String optionalText(String value, String name) {
		if (value == null || value.isBlank()) {
			return null;
		}
		String stripped = value.strip();
		if (stripped.length() > MAX_TEXT_LENGTH) {
			throw new IllegalArgumentException(
					name + " must be at most " + MAX_TEXT_LENGTH + " characters, but was " + stripped.length());
		}
		return stripped;
	}

	public Long getId() {
		return this.id;
	}

	public Batch getBatch() {
		return this.batch;
	}

	public Customer getCustomer() {
		return this.customer;
	}

	public int getQuantity() {
		return this.quantity;
	}

	public BigDecimal getUnitPriceAtReservation() {
		return this.unitPriceAtReservation;
	}

	public ReservationStatus getStatus() {
		return this.status;
	}

	public Fulfillment getFulfillment() {
		return this.fulfillment;
	}

	public String getLocation() {
		return this.location;
	}

	public String getTimeWindow() {
		return this.timeWindow;
	}

	public PaymentMethod getPaymentMethod() {
		return this.paymentMethod;
	}

	public PaymentStatus getPaymentStatus() {
		return this.paymentStatus;
	}

	public Instant getCreatedAt() {
		return this.createdAt;
	}

}
