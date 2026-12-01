package io.github.rosasdev.orderintake.customer;

import java.math.BigDecimal;
import java.util.List;

import io.github.rosasdev.orderintake.reservation.PaymentStatus;
import io.github.rosasdev.orderintake.reservation.ReservationRepository;
import io.github.rosasdev.orderintake.reservation.ReservationStatus;
import io.github.rosasdev.orderintake.shared.ResourceNotFoundException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Customers and what they owe.
 */
@Service
@Transactional
public class CustomerService {

	private final CustomerRepository customers;

	private final ReservationRepository reservations;

	public CustomerService(CustomerRepository customers, ReservationRepository reservations) {
		this.customers = customers;
		this.reservations = reservations;
	}

	public Customer register(String alias, String contact) {
		return this.customers.save(new Customer(alias, contact));
	}

	/**
	 * What the customer owes, per business rule 5: the value of everything they were handed
	 * over and agreed to pay for later, and nothing else.
	 *
	 * <p>Only {@code DELIVERED} reservations count. A {@code CREDIT} agreement on a draft
	 * or a confirmation records an intention, not yet a debt, because the cookie has not
	 * changed hands. Rejected and released reservations never count, since no sale
	 * happened.
	 *
	 * <p>Each reservation contributes its frozen price, so changing a product's price today
	 * cannot alter a debt from last month.
	 */
	@Transactional(readOnly = true)
	public BigDecimal debtOf(Long customerId) {
		require(customerId);
		return this.reservations.sumOutstanding(customerId, ReservationStatus.DELIVERED, PaymentStatus.CREDIT);
	}

	@Transactional(readOnly = true)
	public Customer find(Long customerId) {
		return require(customerId);
	}

	@Transactional(readOnly = true)
	public List<Customer> findAll() {
		return this.customers.findAll();
	}

	private Customer require(Long customerId) {
		return this.customers.findById(customerId)
				.orElseThrow(() -> new ResourceNotFoundException("customer", customerId));
	}

}
