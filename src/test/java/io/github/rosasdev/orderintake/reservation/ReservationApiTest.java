package io.github.rosasdev.orderintake.reservation;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;

import io.github.rosasdev.orderintake.TestcontainersConfiguration;
import io.github.rosasdev.orderintake.batch.Batch;
import io.github.rosasdev.orderintake.batch.BatchRepository;
import io.github.rosasdev.orderintake.customer.Customer;
import io.github.rosasdev.orderintake.customer.CustomerRepository;
import io.github.rosasdev.orderintake.product.Product;
import io.github.rosasdev.orderintake.product.ProductService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The reservation endpoints over HTTP.
 *
 * <p>What matters here is the division of status codes: 400 when the request itself is
 * wrong, 409 when the request is fine but the state refuses it, 404 when something named
 * does not exist. Nothing creates a confirmed reservation, which is ADR-0002 holding at
 * the edge of the system.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class ReservationApiTest {

	@Autowired
	private MockMvc mvc;

	@Autowired
	private ProductService products;

	@Autowired
	private BatchRepository batches;

	@Autowired
	private CustomerRepository customers;

	@Autowired
	private ReservationService reservations;

	@Autowired
	private Clock clock;

	private LocalDate today;

	private Product product;

	private Batch batch;

	private Customer customer;

	@BeforeEach
	void setUp() {
		this.today = LocalDate.now(this.clock);
		this.product = this.products.register("Vanilla with chocolate chips", new BigDecimal("7000"));
		this.batch = this.batches.save(new Batch(this.product, this.today.minusDays(1), this.today.plusDays(2), 20));
		this.customer = this.customers.save(new Customer("Customer A", "@customer_a"));
	}

	private String createBody(int quantity) {
		return """
				{"batchId":%d,"customerId":%d,"quantity":%d}
				""".formatted(this.batch.getId(), this.customer.getId(), quantity);
	}

	private Reservation aDraftOf(int quantity) {
		return this.reservations.createDraft(this.batch.getId(), this.customer.getId(), quantity);
	}

	@Nested
	@DisplayName("creating")
	class Creating {

		@Test
		void alwaysProducesADraftThatNobodyHasPaid() throws Exception {
			mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON).content(createBody(2)))
					.andExpect(status().isCreated())
					.andExpect(jsonPath("$.status").value("DRAFT"))
					.andExpect(jsonPath("$.paymentStatus").value("PENDING"))
					.andExpect(jsonPath("$.paymentMethod").value(nullValue()))
					.andExpect(jsonPath("$.unitPrice").value(7000))
					.andExpect(jsonPath("$.total").value(14000))
					.andExpect(jsonPath("$.customerAlias").value("Customer A"))
					.andExpect(jsonPath("$.fulfillment").value(nullValue()));
		}

		@Test
		void acceptsAPlaceAndTimeWhenTheMessageAlreadyCarriedThem() throws Exception {
			mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON).content("""
					{"batchId":%d,"customerId":%d,"quantity":1,"fulfillment":"DELIVERY",
					 "location":"Building 33","timeWindow":"until 11am"}
					""".formatted(batch.getId(), customer.getId())))
					.andExpect(status().isCreated())
					.andExpect(jsonPath("$.fulfillment").value("DELIVERY"))
					.andExpect(jsonPath("$.location").value("Building 33"))
					.andExpect(jsonPath("$.timeWindow").value("until 11am"));
		}

		@Test
		void refusesToOversellTheBatchWithAConflict() throws Exception {
			aDraftOf(19);

			mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON).content(createBody(2)))
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.title").value("Business rule violated"))
					.andExpect(jsonPath("$.detail").value(containsString("only 1")));
		}

		@Test
		void refusesABatchThatIsNoLongerSellableWithAConflict() throws Exception {
			Batch expired = batches
					.save(new Batch(product, today.minusDays(5), today.minusDays(1), 20));

			mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON).content("""
					{"batchId":%d,"customerId":%d,"quantity":1}
					""".formatted(expired.getId(), customer.getId())))
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.detail").value(containsString("sellable until")));
		}

		@Test
		void refusesADiscontinuedFlavourWithAConflict() throws Exception {
			products.deactivate(product.getId());

			mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON).content(createBody(1)))
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.detail").value(containsString("discontinued")));
		}

		@Test
		void rejectsAMissingBatchOrQuantity() throws Exception {
			mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON)
					.content("{\"customerId\":%d}".formatted(customer.getId())))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.errors.batchId").exists())
					.andExpect(jsonPath("$.errors.quantity").exists());
		}

		@Test
		void answersNotFoundForABatchOrCustomerThatDoesNotExist() throws Exception {
			mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON)
					.content("{\"batchId\":9999,\"customerId\":%d,\"quantity\":1}".formatted(customer.getId())))
					.andExpect(status().isNotFound());

			mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON)
					.content("{\"batchId\":%d,\"customerId\":9999,\"quantity\":1}".formatted(batch.getId())))
					.andExpect(status().isNotFound());
		}

	}

	@Nested
	@DisplayName("transitions")
	class Transitions {

		@Test
		void walkTheHappyPathFromDraftToDelivered() throws Exception {
			Long id = aDraftOf(2).getId();

			mvc.perform(patch("/api/reservations/{id}/fulfillment", id).contentType(MediaType.APPLICATION_JSON)
					.content("{\"fulfillment\":\"PICKUP\",\"location\":\"Cafeteria\",\"timeWindow\":\"noon\"}"))
					.andExpect(status().isOk());
			mvc.perform(post("/api/reservations/{id}/confirm", id))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.status").value("CONFIRMED"));
			mvc.perform(post("/api/reservations/{id}/deliver", id))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.status").value("DELIVERED"));
		}

		@Test
		void rejectADraftAndReturnItsUnits() throws Exception {
			Long id = aDraftOf(20).getId();

			mvc.perform(post("/api/reservations/{id}/reject", id))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.status").value("REJECTED"));
			mvc.perform(get("/api/batches/{id}/availability", batch.getId()))
					.andExpect(jsonPath("$.available").value(20));
		}

		@Test
		void refuseAnIllegalTransitionWithAConflict() throws Exception {
			Long id = aDraftOf(2).getId();
			reservations.reject(id);

			mvc.perform(post("/api/reservations/{id}/confirm", id))
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.detail").value(containsString("cannot become CONFIRMED")));
		}

		@Test
		void refuseDeliveryBeforeTheHandoverIsArrangedWithAConflict() throws Exception {
			Long id = aDraftOf(2).getId();
			reservations.confirm(id);

			mvc.perform(post("/api/reservations/{id}/deliver", id))
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.detail").value(containsString("fulfillment is arranged")));
		}

		@Test
		void refuseReleasingAReservationThatWasAlreadyPaidWithAConflict() throws Exception {
			Long id = aDraftOf(2).getId();
			reservations.confirm(id);
			reservations.updatePayment(id, PaymentMethod.TRANSFER, PaymentStatus.PAID);

			mvc.perform(post("/api/reservations/{id}/release", id))
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.detail").value(containsString("refund the money")));
		}

		@Test
		void refuseRejectingAReservationThatWasAlreadyPaidWithAConflict() throws Exception {
			Long id = aDraftOf(2).getId();
			reservations.updatePayment(id, PaymentMethod.TRANSFER, PaymentStatus.PAID);

			mvc.perform(post("/api/reservations/{id}/reject", id))
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.detail").value(containsString("refund the money")));
		}

		@Test
		void answerNotFoundForAReservationThatDoesNotExist() throws Exception {
			mvc.perform(post("/api/reservations/{id}/confirm", 9999)).andExpect(status().isNotFound());
		}

	}

	@Nested
	@DisplayName("payment and listing")
	class PaymentAndListing {

		@Test
		void recordsACreditAgreement() throws Exception {
			Long id = aDraftOf(2).getId();

			mvc.perform(patch("/api/reservations/{id}/payment", id).contentType(MediaType.APPLICATION_JSON)
					.content("{\"method\":\"CASH\",\"status\":\"CREDIT\"}"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.paymentMethod").value("CASH"))
					.andExpect(jsonPath("$.paymentStatus").value("CREDIT"));
		}

		@Test
		void recordsAPromiseToPayWithoutAMethod() throws Exception {
			Long id = aDraftOf(2).getId();

			mvc.perform(patch("/api/reservations/{id}/payment", id).contentType(MediaType.APPLICATION_JSON)
					.content("{\"status\":\"CREDIT\"}"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.paymentMethod").value(nullValue()));
		}

		@Test
		void refusesAPaymentOnAReservationThatNeverBecameASaleWithAConflict() throws Exception {
			Long id = aDraftOf(2).getId();
			reservations.reject(id);

			mvc.perform(patch("/api/reservations/{id}/payment", id).contentType(MediaType.APPLICATION_JSON)
					.content("{\"method\":\"CASH\",\"status\":\"PAID\"}"))
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.detail").value(containsString("no sale took place")));
		}

		@Test
		void rejectsAnUnknownPaymentStatus() throws Exception {
			Long id = aDraftOf(2).getId();

			mvc.perform(patch("/api/reservations/{id}/payment", id).contentType(MediaType.APPLICATION_JSON)
					.content("{\"method\":\"CASH\",\"status\":\"FIADO\"}"))
					.andExpect(status().isBadRequest());
		}

		@Test
		void rejectsAMissingPaymentStatus() throws Exception {
			Long id = aDraftOf(2).getId();

			mvc.perform(patch("/api/reservations/{id}/payment", id).contentType(MediaType.APPLICATION_JSON)
					.content("{\"method\":\"CASH\"}"))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.errors.status").exists());
		}

		@Test
		void listsOnlyTheDraftsWaitingForTheOwner() throws Exception {
			aDraftOf(1);
			Long confirmed = aDraftOf(2).getId();
			reservations.confirm(confirmed);

			mvc.perform(get("/api/reservations")).andExpect(status().isOk())
					.andExpect(jsonPath("$.length()").value(2));
			mvc.perform(get("/api/reservations").param("status", "DRAFT"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.length()").value(1))
					.andExpect(jsonPath("$[0].status").value("DRAFT"));
		}

		@Test
		void rejectsAnUnknownStatusFilter() throws Exception {
			mvc.perform(get("/api/reservations").param("status", "PENDIENTE"))
					.andExpect(status().isBadRequest());
		}

	}

}
