package io.github.rosasdev.orderintake.reservation;

import java.time.Instant;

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
 * One line of the audit trail ADR-0002 asks for: who did what to a reservation, and how it
 * stood afterwards. Nothing in it can change once written.
 */
@Entity
@Table(name = "reservation_event")
public class ReservationEvent {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "reservation_id", nullable = false, updatable = false)
	private Reservation reservation;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, updatable = false, length = 24)
	private Type type;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, updatable = false, length = 16)
	private Actor actor;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, updatable = false, length = 16)
	private ReservationStatus status;

	@Enumerated(EnumType.STRING)
	@Column(name = "payment_status", nullable = false, updatable = false, length = 16)
	private PaymentStatus paymentStatus;

	@Column(name = "occurred_at", nullable = false, updatable = false)
	private Instant occurredAt;

	protected ReservationEvent() {
		// for Hibernate
	}

	/** Records the reservation as it stands now, so it must be created after the change. */
	ReservationEvent(Reservation reservation, Type type, Actor actor, Instant occurredAt) {
		this.reservation = reservation;
		this.type = type;
		this.actor = actor;
		this.status = reservation.getStatus();
		this.paymentStatus = reservation.getPaymentStatus();
		this.occurredAt = occurredAt;
	}

	public Long getId() {
		return this.id;
	}

	public Type getType() {
		return this.type;
	}

	public Actor getActor() {
		return this.actor;
	}

	public ReservationStatus getStatus() {
		return this.status;
	}

	public PaymentStatus getPaymentStatus() {
		return this.paymentStatus;
	}

	public Instant getOccurredAt() {
		return this.occurredAt;
	}

	public enum Type {

		CREATED, CONFIRMED, REJECTED, DELIVERED, RELEASED, FULFILLMENT_ARRANGED, PAYMENT_UPDATED

	}

}
