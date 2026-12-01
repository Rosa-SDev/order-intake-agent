package io.github.rosasdev.orderintake.customer;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;

import io.github.rosasdev.orderintake.TestcontainersConfiguration;
import io.github.rosasdev.orderintake.batch.Batch;
import io.github.rosasdev.orderintake.batch.BatchRepository;
import io.github.rosasdev.orderintake.product.Product;
import io.github.rosasdev.orderintake.product.ProductService;
import io.github.rosasdev.orderintake.reservation.Fulfillment;
import io.github.rosasdev.orderintake.reservation.PaymentMethod;
import io.github.rosasdev.orderintake.reservation.PaymentStatus;
import io.github.rosasdev.orderintake.reservation.Reservation;
import io.github.rosasdev.orderintake.reservation.ReservationRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Customers over HTTP, and the debt endpoint the discovery cared most about.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class CustomerApiTest {

	@Autowired
	private MockMvc mvc;

	@Autowired
	private ProductService products;

	@Autowired
	private BatchRepository batches;

	@Autowired
	private CustomerRepository customers;

	@Autowired
	private ReservationRepository reservations;

	@Autowired
	private Clock clock;

	private Batch batch;

	@BeforeEach
	void setUp() {
		LocalDate today = LocalDate.now(this.clock);
		Product product = this.products.register("Vanilla with chocolate chips", new BigDecimal("7000"));
		this.batch = this.batches.save(new Batch(product, today.minusDays(1), today.plusDays(2), 20));
	}

	private Reservation aDeliveredReservation(Customer customer, int quantity, PaymentStatus paymentStatus) {
		Reservation reservation = this.reservations
				.save(new Reservation(this.batch, customer, quantity, this.clock.instant()));
		reservation.arrangeFulfillment(Fulfillment.PICKUP, "Cafeteria", "around noon");
		reservation.confirm();
		reservation.deliver();
		reservation.updatePayment(PaymentMethod.CASH, paymentStatus);
		return reservation;
	}

	@Test
	void registersACustomerWithAnAliasOnly() throws Exception {
		this.mvc.perform(post("/api/customers").contentType(MediaType.APPLICATION_JSON)
				.content("{\"alias\":\"Customer A\"}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.id").isNumber())
				.andExpect(jsonPath("$.alias").value("Customer A"))
				.andExpect(jsonPath("$.contact").value(org.hamcrest.Matchers.nullValue()));
	}

	@Test
	void listsCustomersIncludingTwoWhoShareAnAlias() throws Exception {
		this.customers.save(new Customer("Ana", "@ana_one"));
		this.customers.save(new Customer("Ana", "@ana_two"));

		this.mvc.perform(get("/api/customers"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(2));
	}

	@Test
	void reportsNoDebtForANewCustomer() throws Exception {
		Customer customer = this.customers.save(new Customer("Customer A", null));

		this.mvc.perform(get("/api/customers/{id}/debt", customer.getId()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.customerId").value(customer.getId()))
				.andExpect(jsonPath("$.outstanding").value(0));
	}

	@Test
	void reportsWhatWasHandedOverOnCredit() throws Exception {
		Customer customer = this.customers.save(new Customer("Customer A", null));
		aDeliveredReservation(customer, 2, PaymentStatus.CREDIT);

		this.mvc.perform(get("/api/customers/{id}/debt", customer.getId()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.outstanding").value(14000));
	}

	@Test
	void doesNotCountWhatWasAlreadyPaid() throws Exception {
		Customer customer = this.customers.save(new Customer("Customer A", null));
		aDeliveredReservation(customer, 2, PaymentStatus.CREDIT);
		aDeliveredReservation(customer, 3, PaymentStatus.PAID);

		this.mvc.perform(get("/api/customers/{id}/debt", customer.getId()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.outstanding").value(14000));
	}

	@Test
	void rejectsACustomerWithoutAnAlias() throws Exception {
		this.mvc.perform(post("/api/customers").contentType(MediaType.APPLICATION_JSON)
				.content("{\"contact\":\"@nobody\"}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.alias").exists());
	}

	@Test
	void rejectsAnAliasLongerThanTheColumn() throws Exception {
		this.mvc.perform(post("/api/customers").contentType(MediaType.APPLICATION_JSON)
				.content("{\"alias\":\"" + "x".repeat(61) + "\"}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.alias").exists());
	}

	@Test
	void answersNotFoundForACustomerThatDoesNotExist() throws Exception {
		this.mvc.perform(get("/api/customers/{id}/debt", 9999)).andExpect(status().isNotFound());
		this.mvc.perform(get("/api/customers/{id}", 9999)).andExpect(status().isNotFound());
	}

}
