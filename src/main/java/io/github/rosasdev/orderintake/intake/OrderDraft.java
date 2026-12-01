package io.github.rosasdev.orderintake.intake;

import java.util.Set;

import io.github.rosasdev.orderintake.reservation.Fulfillment;
import io.github.rosasdev.orderintake.reservation.PaymentMethod;

/**
 * An order as deterministic code understood it: the model's interpretation after checking
 * it against the catalog.
 *
 * <p>Not a {@code Reservation} in {@code DRAFT}. It is not stored and holds no stock, so it
 * says nothing about availability; it is what a reservation could be created from.
 *
 * @param productId the active flavor to reserve, or null when {@code issues} says why not
 * @param productMentioned the flavor as it was interpreted, kept so that a person can see
 * what an unknown or discontinued flavor was; null when none was named
 * @param issues what stands between this draft and a reservation; place and time are not
 * among them, because a reservation can be created without them
 */
public record OrderDraft(Long productId, String productMentioned, Integer quantity, Fulfillment fulfillment,
		String location, String timeWindow, PaymentMethod paymentMethod, boolean creditRequested,
		Set<Issue> issues) {

	public OrderDraft {
		issues = Set.copyOf(issues);
	}

	public boolean isReadyToReserve() {
		return this.issues.isEmpty();
	}

	public enum Issue {

		/** The message does not say how many. Never assumed. */
		MISSING_QUANTITY,

		/** No single flavor is named and the catalog does not leave only one choice. */
		MISSING_PRODUCT,

		/** The flavor named is not in the catalog. */
		UNKNOWN_PRODUCT,

		/** The flavor named is no longer sold. */
		DISCONTINUED_PRODUCT

	}

}
