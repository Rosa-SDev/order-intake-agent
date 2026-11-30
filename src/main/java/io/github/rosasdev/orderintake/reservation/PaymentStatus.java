package io.github.rosasdev.orderintake.reservation;

/**
 * Where the money is.
 *
 * <ul>
 * <li>{@code PENDING} — nothing received, and no agreement to pay later.
 * <li>{@code PAID} — the owner verified the money arrived, in cash or in her bank app.
 * <li>{@code CREDIT} — the owner agreed the customer pays later. Accepting credit is a
 * trust decision about a person, so it is always hers to make.
 * </ul>
 */
public enum PaymentStatus {

	PENDING,

	PAID,

	CREDIT

}
