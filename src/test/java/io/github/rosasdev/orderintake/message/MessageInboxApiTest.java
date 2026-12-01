package io.github.rosasdev.orderintake.message;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Set;

import io.github.rosasdev.orderintake.TestcontainersConfiguration;
import io.github.rosasdev.orderintake.batch.Batch;
import io.github.rosasdev.orderintake.batch.BatchRepository;
import io.github.rosasdev.orderintake.customer.Customer;
import io.github.rosasdev.orderintake.customer.CustomerRepository;
import io.github.rosasdev.orderintake.intake.Intent;
import io.github.rosasdev.orderintake.intake.OrderDraft;
import io.github.rosasdev.orderintake.product.Product;
import io.github.rosasdev.orderintake.product.ProductRepository;
import io.github.rosasdev.orderintake.reservation.ReservationService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The owner's inbox and the approvals, with no model involved. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class MessageInboxApiTest {

	@Autowired
	private MockMvc mvc;

	@Autowired
	private MessageService messages;

	@Autowired
	private ReservationService reservations;

	@Autowired
	private ProductRepository products;

	@Autowired
	private BatchRepository batches;

	@Autowired
	private CustomerRepository customers;

	@Autowired
	private Clock clock;

	private Product product;

	private Batch batch;

	private Long customerId;

	@BeforeEach
	void setUp() {
		LocalDate today = LocalDate.now(this.clock);
		this.product = this.products.save(new Product("Vainilla con chips", new BigDecimal("7000")));
		this.batch = this.batches.save(new Batch(this.product, today, today.plusDays(2), 20));
		this.customerId = this.customers.save(new Customer("Customer A", null)).getId();
	}

	private Long aDraftedMessage() {
		Long id = this.messages.receive(this.customerId, "fíame dos y el viernes te cancelo").getId();
		this.messages.understoodAs(id, Intent.RESERVE, true);
		this.messages.draft(id, new OrderDraft(this.product.getId(), null, 2, null, null, null, null, true, Set.of()));
		return id;
	}

	@Test
	void showsTheOriginalMessageNextToItsDraft() throws Exception {
		aDraftedMessage();

		this.mvc.perform(get("/api/approvals"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(1))
				.andExpect(jsonPath("$[0].quantity").value(2))
				.andExpect(jsonPath("$[0].total").value(14000))
				.andExpect(jsonPath("$[0].paymentStatus").value("PENDING"))
				.andExpect(jsonPath("$[0].originalMessage.text").value("fíame dos y el viernes te cancelo"))
				.andExpect(jsonPath("$[0].originalMessage.creditRequested").value(true));
	}

	@Test
	void showsADraftCreatedByHandWithoutAMessage() throws Exception {
		this.reservations.createDraft(this.batch.getId(), this.customerId, 1);

		this.mvc.perform(get("/api/approvals"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].originalMessage").value(nullValue()));
	}

	@Test
	void approvingTakesTheDraftAndItsMessageOffTheLists() throws Exception {
		Long id = aDraftedMessage();
		Long reservationId = this.messages.find(id).getReservation().getId();
		this.mvc.perform(get("/api/messages").param("open", "true")).andExpect(jsonPath("$.length()").value(1));

		this.mvc.perform(post("/api/reservations/{id}/confirm", reservationId)).andExpect(status().isOk());

		this.mvc.perform(get("/api/approvals")).andExpect(jsonPath("$.length()").value(0));
		this.mvc.perform(get("/api/messages").param("open", "true")).andExpect(jsonPath("$.length()").value(0));
		this.mvc.perform(get("/api/messages")).andExpect(jsonPath("$.length()").value(1));
	}

	@Test
	void keepsWhatIsNotAnOrderInTheInboxUntilResolved() throws Exception {
		Long id = this.messages.receive(this.customerId, "ya te transferí").getId();
		this.messages.leaveToOwner(id, ReviewReason.NOT_AN_ORDER);

		this.mvc.perform(get("/api/messages").param("open", "true"))
				.andExpect(jsonPath("$[0].text").value("ya te transferí"))
				.andExpect(jsonPath("$[0].reviewReason").value("NOT_AN_ORDER"));
		this.mvc.perform(post("/api/messages/{id}/resolve", id))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.open").value(false));
		this.mvc.perform(get("/api/messages").param("open", "true")).andExpect(jsonPath("$.length()").value(0));
	}

	@Test
	void refusesToResolveAMessageWhoseDraftWaits() throws Exception {
		this.mvc.perform(post("/api/messages/{id}/resolve", aDraftedMessage())).andExpect(status().isConflict());
	}

	@Test
	void answersNotFoundForAMessageThatDoesNotExist() throws Exception {
		this.mvc.perform(get("/api/messages/{id}", 999999)).andExpect(status().isNotFound());
	}

}
