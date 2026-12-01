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
import io.github.rosasdev.orderintake.product.ProductRepository;
import io.github.rosasdev.orderintake.reservation.ReservationEvent.Type;
import io.github.rosasdev.orderintake.shared.DomainRuleViolationException;
import io.github.rosasdev.orderintake.shared.ResourceNotFoundException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The audit trail of ADR-0002, and the only operation the agent has on a reservation. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class ReservationAuditTest {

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

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private MockMvc mvc;

	private LocalDate today;

	private Product product;

	private Long customerId;

	@BeforeEach
	void setUp() {
		this.today = LocalDate.now(this.clock);
		this.product = this.products.save(new Product("Vainilla con chips", new BigDecimal("7000")));
		this.customerId = this.customers.save(new Customer("Customer A", null)).getId();
	}

	private Batch aBatch(int quantity, int sellableForDays) {
		return this.batches.save(new Batch(this.product, this.today.minusDays(10),
				this.today.plusDays(sellableForDays), quantity));
	}

	private Reservation agentDraft(int quantity) {
		return this.reservations.createDraftForAgent(this.product.getId(), this.customerId, quantity, null, null, null,
				null);
	}

	@Test
	void recordsEveryStepWithItsActor() {
		aBatch(20, 2);
		Long id = agentDraft(2).getId();
		this.reservations.confirm(id);
		this.reservations.arrangeFulfillment(id, Fulfillment.PICKUP, null, null);
		this.reservations.updatePayment(id, PaymentMethod.TRANSFER, PaymentStatus.CREDIT);
		this.reservations.deliver(id);

		assertThat(this.reservations.history(id))
				.extracting(ReservationEvent::getType, ReservationEvent::getActor, ReservationEvent::getStatus,
						ReservationEvent::getPaymentStatus)
				.containsExactly(
						tuple(Type.CREATED, Actor.AGENT, ReservationStatus.DRAFT, PaymentStatus.PENDING),
						tuple(Type.CONFIRMED, Actor.OWNER, ReservationStatus.CONFIRMED, PaymentStatus.PENDING),
						tuple(Type.FULFILLMENT_ARRANGED, Actor.OWNER, ReservationStatus.CONFIRMED,
								PaymentStatus.PENDING),
						tuple(Type.PAYMENT_UPDATED, Actor.OWNER, ReservationStatus.CONFIRMED, PaymentStatus.CREDIT),
						tuple(Type.DELIVERED, Actor.OWNER, ReservationStatus.DELIVERED, PaymentStatus.CREDIT));
	}

	@Test
	void recordsRejectionsAndReleases() {
		Long batchId = aBatch(20, 2).getId();
		Long rejected = this.reservations.createDraft(batchId, this.customerId, 1).getId();
		this.reservations.reject(rejected);
		Long released = this.reservations.createDraft(batchId, this.customerId, 1).getId();
		this.reservations.confirm(released);
		this.reservations.release(released);

		assertThat(this.reservations.history(rejected)).extracting(ReservationEvent::getType)
				.containsExactly(Type.CREATED, Type.REJECTED);
		assertThat(this.reservations.history(released)).extracting(ReservationEvent::getType)
				.containsExactly(Type.CREATED, Type.CONFIRMED, Type.RELEASED);
		assertThat(this.reservations.history(released)).extracting(ReservationEvent::getActor)
				.containsOnly(Actor.OWNER);
	}

	@Test
	void recordsNothingForAnOperationThatWasRefused() {
		aBatch(20, 2);
		Long id = agentDraft(1).getId();

		assertThatExceptionOfType(DomainRuleViolationException.class).isThrownBy(() -> this.reservations.deliver(id));

		assertThat(this.reservations.history(id)).hasSize(1);
	}

	@Test
	void anAgentDraftIsUnpaidAndKeepsWhatWasArranged() {
		aBatch(20, 2);

		Reservation draft = this.reservations.createDraftForAgent(this.product.getId(), this.customerId, 2,
				Fulfillment.DELIVERY, "bloque 33", "a las 11", PaymentMethod.TRANSFER);

		assertThat(draft.getStatus()).isEqualTo(ReservationStatus.DRAFT);
		assertThat(draft.getPaymentStatus()).isEqualTo(PaymentStatus.PENDING);
		assertThat(draft.getPaymentMethod()).isEqualTo(PaymentMethod.TRANSFER);
		assertThat(draft.getLocation()).isEqualTo("bloque 33");
	}

	@Test
	void anAgentDraftTakesTheBatchThatExpiresFirstAndCanCoverIt() {
		aBatch(20, -1);
		Batch later = aBatch(20, 5);
		Batch sooner = aBatch(3, 1);

		assertThat(agentDraft(3).getBatch().getId()).isEqualTo(sooner.getId());
		assertThat(agentDraft(1).getBatch().getId()).isEqualTo(later.getId());
	}

	@Test
	void anAgentDraftIsNeverSplitAcrossBatches() {
		aBatch(3, 1);
		aBatch(3, 2);

		assertThatExceptionOfType(DomainRuleViolationException.class).isThrownBy(() -> agentDraft(4))
				.withMessageContaining("4 units");
	}

	/** The last barrier, checked with raw SQL because no code path can attempt it. */
	@ParameterizedTest
	@CsvSource({ "CONFIRMED, CONFIRMED, PENDING", "PAYMENT_UPDATED, DRAFT, CREDIT", "CREATED, DRAFT, CREDIT",
			"RELEASED, RELEASED, PENDING" })
	void theDatabaseRefusesAnAgentThatDoesMoreThanDraft(String type, String status, String paymentStatus) {
		aBatch(20, 2);
		Long id = agentDraft(1).getId();

		assertThatExceptionOfType(DataIntegrityViolationException.class)
				.isThrownBy(() -> insertEvent(id, type, "AGENT", status, paymentStatus))
				.withMessageContaining("reservation_event_agent_only_drafts");
	}

	/** Negative control: the same helper does insert a row the rules allow. */
	@Test
	void theDatabaseAcceptsTheOwnerDoingIt() {
		aBatch(20, 2);
		Long id = agentDraft(1).getId();

		insertEvent(id, "CONFIRMED", "OWNER", "CONFIRMED", "CREDIT");

		assertThat(this.reservations.history(id)).hasSize(2);
	}

	@Test
	void exposesTheHistory() throws Exception {
		aBatch(20, 2);
		Long id = agentDraft(1).getId();

		this.mvc.perform(get("/api/reservations/{id}/events", id))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(1))
				.andExpect(jsonPath("$[0].type").value("CREATED"))
				.andExpect(jsonPath("$[0].actor").value("AGENT"));
		this.mvc.perform(get("/api/reservations/{id}/events", 999999)).andExpect(status().isNotFound());
	}

	@Test
	void hasNoHistoryForAReservationThatDoesNotExist() {
		assertThatExceptionOfType(ResourceNotFoundException.class)
				.isThrownBy(() -> this.reservations.history(999999L));
	}

	private void insertEvent(Long id, String type, String actor, String status, String paymentStatus) {
		this.jdbc.update("""
				INSERT INTO reservation_event (reservation_id, type, actor, status, payment_status, occurred_at)
				VALUES (?, ?, ?, ?, ?, now())
				""", id, type, actor, status, paymentStatus);
	}

}
