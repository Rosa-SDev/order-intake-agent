package io.github.rosasdev.orderintake.reservation;

/**
 * How the customer pays. Independent of {@link PaymentStatus}: a customer can agree to pay
 * cash later, or to transfer later, and both are credit sales until the money arrives.
 */
public enum PaymentMethod {

	CASH,

	TRANSFER

}
