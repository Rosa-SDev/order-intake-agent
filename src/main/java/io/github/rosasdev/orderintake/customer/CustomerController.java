package io.github.rosasdev.orderintake.customer;

import java.math.BigDecimal;
import java.net.URI;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Customers and the one question the discovery called the worst pain point: who owes how
 * much.
 */
@RestController
@RequestMapping("/api/customers")
class CustomerController {

	private final CustomerService customers;

	CustomerController(CustomerService customers) {
		this.customers = customers;
	}

	@PostMapping
	ResponseEntity<CustomerResponse> register(@Valid @RequestBody RegisterCustomerRequest request) {
		Customer customer = this.customers.register(request.alias(), request.contact());
		return ResponseEntity.created(URI.create("/api/customers/" + customer.getId()))
				.body(CustomerResponse.of(customer));
	}

	@GetMapping
	List<CustomerResponse> list() {
		return this.customers.findAll().stream().map(CustomerResponse::of).toList();
	}

	@GetMapping("/{id}")
	CustomerResponse find(@PathVariable Long id) {
		return CustomerResponse.of(this.customers.find(id));
	}

	/** What was handed over on credit and not yet paid, at the frozen prices. */
	@GetMapping("/{id}/debt")
	DebtResponse debt(@PathVariable Long id) {
		return new DebtResponse(id, this.customers.debtOf(id));
	}

	record RegisterCustomerRequest(@NotBlank @Size(max = 60) String alias, @Size(max = 120) String contact) {
	}

	record CustomerResponse(Long id, String alias, String contact) {

		static CustomerResponse of(Customer customer) {
			return new CustomerResponse(customer.getId(), customer.getAlias(), customer.getContact());
		}

	}

	record DebtResponse(Long customerId, BigDecimal outstanding) {
	}

}
