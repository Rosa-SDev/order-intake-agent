package io.github.rosasdev.orderintake.reservation;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * The lifecycle of a reservation, declared as a graph so that it can be read against the
 * state diagram in {@code docs/domain-model.md} and tested as a complete matrix.
 *
 * <p>Only the four transitions below are legal; every other pair is rejected. Keeping the
 * graph here rather than spread across the entity's methods is what makes that guarantee
 * auditable: the table is the specification.
 *
 * <p>This type answers whether a transition is allowed, never who is allowed to request
 * it. Authorization is a separate concern.
 */
public enum ReservationStatus {

	DRAFT,

	CONFIRMED,

	DELIVERED,

	REJECTED,

	RELEASED;

	private static final Map<ReservationStatus, Set<ReservationStatus>> ALLOWED = Map.of(
			DRAFT, EnumSet.of(CONFIRMED, REJECTED),
			CONFIRMED, EnumSet.of(DELIVERED, RELEASED),
			DELIVERED, EnumSet.noneOf(ReservationStatus.class),
			REJECTED, EnumSet.noneOf(ReservationStatus.class),
			RELEASED, EnumSet.noneOf(ReservationStatus.class));

	private static final Set<ReservationStatus> HOLDING_STOCK = Collections
			.unmodifiableSet(EnumSet.of(DRAFT, CONFIRMED));

	/**
	 * The states whose units are promised to someone and therefore still held against the
	 * batch, as business rule 1 defines them. Lives here rather than in a service so that
	 * everything counting stock agrees on the same answer.
	 */
	public static Set<ReservationStatus> holdingStock() {
		return HOLDING_STOCK;
	}

	public boolean canTransitionTo(ReservationStatus next) {
		if (next == null) {
			throw new IllegalArgumentException("next status must not be null");
		}
		return ALLOWED.get(this).contains(next);
	}

	/**
	 * Whether the reservation has reached an end state from which nothing else can happen.
	 */
	public boolean isTerminal() {
		return ALLOWED.get(this).isEmpty();
	}

}
