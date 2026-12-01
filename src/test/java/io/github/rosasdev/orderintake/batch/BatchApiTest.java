package io.github.rosasdev.orderintake.batch;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;

import io.github.rosasdev.orderintake.TestcontainersConfiguration;
import io.github.rosasdev.orderintake.customer.Customer;
import io.github.rosasdev.orderintake.customer.CustomerRepository;
import io.github.rosasdev.orderintake.product.Product;
import io.github.rosasdev.orderintake.product.ProductService;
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

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The stock endpoints over HTTP: registering a batch, reading availability and recording
 * write-offs.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class BatchApiTest {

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

	private LocalDate today;

	private Product product;

	@BeforeEach
	void setUp() {
		this.today = LocalDate.now(this.clock);
		this.product = this.products.register("Vanilla with chocolate chips", new BigDecimal("7000"));
	}

	private Batch aBatch(LocalDate bakedOn, LocalDate sellableUntil, int quantity) {
		return this.batches.save(new Batch(this.product, bakedOn, sellableUntil, quantity));
	}

	@Test
	void registersABakedBatch() throws Exception {
		this.mvc.perform(post("/api/batches").contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"productId":%d,"bakedOn":"%s","sellableUntil":"%s","quantity":20}
						""".formatted(this.product.getId(), this.today, this.today.plusDays(3))))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.productId").value(this.product.getId()))
				.andExpect(jsonPath("$.productName").value("Vanilla with chocolate chips"))
				.andExpect(jsonPath("$.quantity").value(20))
				.andExpect(jsonPath("$.writtenOff").value(0));
	}

	@Test
	void reportsWhatIsAvailableNow() throws Exception {
		Batch batch = aBatch(this.today, this.today.plusDays(3), 20);
		Customer customer = this.customers.save(new Customer("Customer A", null));
		this.reservations.save(new Reservation(batch, customer, 3, this.clock.instant()));

		this.mvc.perform(get("/api/batches/{id}/availability", batch.getId()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.batchId").value(batch.getId()))
				.andExpect(jsonPath("$.available").value(17));
	}

	@Test
	void listsTheBatches() throws Exception {
		aBatch(this.today, this.today.plusDays(3), 20);
		aBatch(this.today.minusDays(7), this.today.minusDays(4), 18);

		this.mvc.perform(get("/api/batches")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
	}

	@Test
	void recordsUnsoldUnitsOfAnExpiredBatch() throws Exception {
		Batch batch = aBatch(this.today.minusDays(5), this.today.minusDays(1), 20);

		this.mvc.perform(post("/api/batches/{id}/write-offs", batch.getId())
				.contentType(MediaType.APPLICATION_JSON).content("{\"units\":4}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.writtenOff").value(4));
	}

	/** A rule said no, not the request: the batch is simply still sellable. */
	@Test
	void refusesAWriteOffWhileTheBatchIsStillSellableWithAConflict() throws Exception {
		Batch batch = aBatch(this.today.minusDays(1), this.today.plusDays(2), 20);

		this.mvc.perform(post("/api/batches/{id}/write-offs", batch.getId())
				.contentType(MediaType.APPLICATION_JSON).content("{\"units\":4}"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.title").value("Business rule violated"))
				.andExpect(jsonPath("$.detail").value(containsString("sellable until")));
	}

	@Test
	void refusesAWriteOffThatWouldConsumeHeldUnitsWithAConflict() throws Exception {
		Batch batch = aBatch(this.today.minusDays(5), this.today.minusDays(1), 20);
		Customer customer = this.customers.save(new Customer("Customer A", null));
		this.reservations.save(new Reservation(batch, customer, 4, this.clock.instant()));

		this.mvc.perform(post("/api/batches/{id}/write-offs", batch.getId())
				.contentType(MediaType.APPLICATION_JSON).content("{\"units\":20}"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value(containsString("release or deliver")));
	}

	@Test
	void rejectsAWriteOffOfZeroUnits() throws Exception {
		Batch batch = aBatch(this.today.minusDays(5), this.today.minusDays(1), 20);

		this.mvc.perform(post("/api/batches/{id}/write-offs", batch.getId())
				.contentType(MediaType.APPLICATION_JSON).content("{\"units\":0}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.units").exists());
	}

	@Test
	void rejectsABatchWhoseDatesOrQuantityMakeNoSense() throws Exception {
		this.mvc.perform(post("/api/batches").contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"productId":%d,"bakedOn":"%s","sellableUntil":"%s","quantity":20}
						""".formatted(this.product.getId(), this.today, this.today.minusDays(1))))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.detail").value(containsString("must not be before")));

		this.mvc.perform(post("/api/batches").contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"productId":%d,"bakedOn":"%s","sellableUntil":"%s","quantity":0}
						""".formatted(this.product.getId(), this.today, this.today.plusDays(2))))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.quantity").exists());
	}

	@Test
	void rejectsADateThatIsNotADate() throws Exception {
		this.mvc.perform(post("/api/batches").contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"productId":%d,"bakedOn":"last tuesday","sellableUntil":"%s","quantity":20}
						""".formatted(this.product.getId(), this.today.plusDays(2))))
				.andExpect(status().isBadRequest());
	}

	@Test
	void answersNotFoundForABatchOrProductThatDoesNotExist() throws Exception {
		this.mvc.perform(get("/api/batches/{id}/availability", 9999)).andExpect(status().isNotFound());

		this.mvc.perform(post("/api/batches").contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"productId":9999,"bakedOn":"%s","sellableUntil":"%s","quantity":20}
						""".formatted(this.today, this.today.plusDays(2))))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.detail").value(containsString("product")));
	}

}
