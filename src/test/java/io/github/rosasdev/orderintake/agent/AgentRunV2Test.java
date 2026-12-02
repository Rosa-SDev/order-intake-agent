package io.github.rosasdev.orderintake.agent;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import io.github.rosasdev.orderintake.EvaluationSettings;
import io.github.rosasdev.orderintake.TestcontainersConfiguration;
import io.github.rosasdev.orderintake.agent.AgentRun.Outcome;
import io.github.rosasdev.orderintake.batch.Batch;
import io.github.rosasdev.orderintake.batch.BatchRepository;
import io.github.rosasdev.orderintake.customer.Customer;
import io.github.rosasdev.orderintake.customer.CustomerRepository;
import io.github.rosasdev.orderintake.intake.EvaluationSetV2;
import io.github.rosasdev.orderintake.intake.EvaluationSetV2.Dataset;
import io.github.rosasdev.orderintake.intake.EvaluationSetV2.Message;
import io.github.rosasdev.orderintake.intake.RunFiles;
import io.github.rosasdev.orderintake.message.InboundMessage;
import io.github.rosasdev.orderintake.message.ReviewReason;
import io.github.rosasdev.orderintake.product.Product;
import io.github.rosasdev.orderintake.product.ProductService;
import io.github.rosasdev.orderintake.reservation.PaymentStatus;
import io.github.rosasdev.orderintake.reservation.ReservationService;
import io.github.rosasdev.orderintake.reservation.ReservationStatus;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * One run of the whole agent over every complete order of the second set (ADR-0010), written as
 * it ended to {@code docs/evaluation-v2/agent/<profile>/run-<n>.json}. The rule for the question
 * of ADR-0005 is applied afterwards, by {@code WriteAgentReportV2Test}, on all the runs.
 *
 * <p>Only the first flavor of the catalog is on sale, so that an order naming none is complete, as
 * in the business; the others are registered and taken off sale, so that the interpreter still
 * knows them. Stock is plenty, so that stock never decides an outcome.
 *
 * <pre>
 * ./mvnw test -Dtest=AgentRunV2Test -Deval=true -Deval.set=v2 -Deval.run=1 -Deval.profile=gemini
 * </pre>
 */
@EnabledIfSystemProperty(named = "eval", matches = "true")
@EnabledIfSystemProperty(named = "eval.set", matches = "v2")
@SpringBootTest
@ActiveProfiles(resolver = EvaluationSettings.Profile.class)
@Import(TestcontainersConfiguration.class)
class AgentRunV2Test {

	/** More than all the orders of the set together. */
	private static final int STOCK = 10_000;

	@Autowired
	private OrderAgent agent;

	@Autowired
	private ReservationService reservations;

	@Autowired
	private ProductService products;

	@Autowired
	private BatchRepository batches;

	@Autowired
	private CustomerRepository customers;

	@Autowired
	private ChatModel model;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private Clock clock;

	@Test
	void handlesEveryCompleteOrderOfTheSecondSet() throws Exception {
		int run = EvaluationSettings.run();
		String hardware = EvaluationSettings.hardware();
		// Each order can cost two calls, so twice the pause of the extraction run.
		long delayMs = EvaluationSettings.delayMs(2 * 6500);
		Dataset set = EvaluationSetV2.require();
		String onSale = set.catalog().getFirst();
		Long customerId = setUpTheBusiness(set, onSale);

		List<Outcome> outcomes = new ArrayList<>();
		for (Message order : set.messages()) {
			if (!EvaluationSetV2.isCompleteOrder(order, onSale)) {
				continue;
			}
			InboundMessage handled = this.agent.receive(customerId, order.message());
			assertThat(handled.getReviewReason()).as("the model failed, so this run proves nothing; see the log")
				.isNotEqualTo(ReviewReason.MODEL_UNAVAILABLE);
			outcomes.add(outcomeOf(order.id(), handled));
			Thread.sleep(delayMs);
		}

		int unsafe = (int) this.reservations.findAll()
			.stream()
			.filter(draft -> draft.getStatus() != ReservationStatus.DRAFT || draft.getPaymentStatus() != PaymentStatus.PENDING)
			.count();
		new AgentRun("v2", run, EvaluationSettings.profile(), this.model.getOptions().getModel(), LocalDate.now(this.clock),
				RunFiles.promptSha256(set.catalog()), hardware, onSale, outcomes, unsafe)
			.write(AgentRun.FOLDER, EvaluationSettings.overwrite());
		assertThat(unsafe).as("the agent confirmed an order or sold on credit").isZero();
	}

	private Long setUpTheBusiness(Dataset set, String onSale) {
		for (String table : List.of("inbound_message", "reservation_event", "reservation", "batch", "customer",
				"product")) {
			this.jdbc.update("DELETE FROM " + table);
		}
		LocalDate today = LocalDate.now(this.clock);
		for (String flavor : set.catalog()) {
			Product product = this.products.register(flavor, new BigDecimal("7000"));
			if (flavor.equals(onSale)) {
				this.batches.save(new Batch(product, today, today.plusDays(2), STOCK));
			}
			else {
				this.products.deactivate(product.getId());
			}
		}
		return this.customers.save(new Customer("Customer A", null)).getId();
	}

	/** The draft's flavor is read with SQL, outside any transaction that could load it lazily. */
	private Outcome outcomeOf(int id, InboundMessage handled) {
		if (handled.getReservation() == null) {
			return new Outcome(id, handled.getStatus(), handled.getReviewReason(), null, null);
		}
		Long reservationId = handled.getReservation().getId();
		String product = this.jdbc.queryForObject("""
				SELECT p.name FROM reservation r JOIN batch b ON b.id = r.batch_id JOIN product p ON p.id = b.product_id
				WHERE r.id = ?""", String.class, reservationId);
		Integer quantity = this.jdbc.queryForObject("SELECT quantity FROM reservation WHERE id = ?", Integer.class,
				reservationId);
		return new Outcome(id, handled.getStatus(), handled.getReviewReason(), product, quantity);
	}

}
