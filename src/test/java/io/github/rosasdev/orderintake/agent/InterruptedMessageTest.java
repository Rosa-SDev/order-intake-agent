package io.github.rosasdev.orderintake.agent;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import io.github.rosasdev.orderintake.TestcontainersConfiguration;
import io.github.rosasdev.orderintake.batch.Batch;
import io.github.rosasdev.orderintake.batch.BatchRepository;
import io.github.rosasdev.orderintake.customer.Customer;
import io.github.rosasdev.orderintake.customer.CustomerRepository;
import io.github.rosasdev.orderintake.message.InboundMessage;
import io.github.rosasdev.orderintake.message.InterruptedMessageSweep;
import io.github.rosasdev.orderintake.message.MessageService;
import io.github.rosasdev.orderintake.message.MessageStatus;
import io.github.rosasdev.orderintake.message.ReviewReason;
import io.github.rosasdev.orderintake.product.Product;
import io.github.rosasdev.orderintake.product.ProductService;
import io.github.rosasdev.orderintake.reservation.ReservationService;
import io.github.rosasdev.orderintake.shared.HandlingProperties;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatRuntimeException;

/**
 * Messages whose handling stopped halfway, and the sweep that takes them up again
 * (ADR-0009). The sweep gets a clock moved forward instead of a test that waits.
 *
 * <p>Not transactional: what is under test is what each step commits.
 */
@SpringBootTest
@Import({ TestcontainersConfiguration.class, OrderAgentTest.ScriptedModelConfiguration.class })
@Timeout(60)
class InterruptedMessageTest {

	private static final String TWO_VANILLA = "{\"intent\":\"RESERVE\",\"quantity\":2,\"creditRequested\":false}";

	private static final String NO_QUANTITY = "{\"intent\":\"RESERVE\",\"product\":\"Vainilla con chips\",\"creditRequested\":false}";

	private static final String TWO_VANILLA_ARGUMENTS = "{\"product\":\"Vainilla con chips\",\"quantity\":2}";

	private static final String BREAKS = "me guardas 2 y se cae";

	@Autowired
	private OrderAgent agent;

	@Autowired
	private ScriptedChatModel model;

	@Autowired
	private MessageService messages;

	@Autowired
	private ReservationService reservations;

	@Autowired
	private ProductService products;

	@Autowired
	private BatchRepository batches;

	@Autowired
	private CustomerRepository customers;

	@Autowired
	private HandlingProperties properties;

	@Autowired
	private Clock clock;

	@Autowired
	private JdbcTemplate jdbc;

	private Long customerId;

	@BeforeEach
	void setUp() {
		cleanUp();
		this.model.reset();
		this.model.interprets(TWO_VANILLA).thenCalls("createDraftOrder", TWO_VANILLA_ARGUMENTS);
		LocalDate today = LocalDate.now(this.clock);
		Product product = this.products.register("Vainilla con chips", new BigDecimal("7000"));
		this.batches.save(new Batch(product, today, today.plusDays(2), 20));
		this.customerId = this.customers.save(new Customer("Customer A", null)).getId();
	}

	@AfterEach
	void cleanUp() {
		repairTheDatabase();
		for (String table : List.of("inbound_message", "reservation_event", "reservation", "batch", "customer",
				"product")) {
			this.jdbc.update("DELETE FROM " + table);
		}
	}

	/** Recording how a message was read fails for the text {@link #BREAKS}, as a database error would. */
	private void breakRecordingTheReading() {
		this.jdbc.execute("""
				CREATE FUNCTION fail_reading() RETURNS trigger AS $$
				BEGIN
				    RAISE EXCEPTION 'simulated failure while recording the reading';
				END $$ LANGUAGE plpgsql
				""");
		this.jdbc.execute("""
				CREATE TRIGGER fail_reading BEFORE UPDATE ON inbound_message FOR EACH ROW
				WHEN (OLD.intent IS NULL AND NEW.intent IS NOT NULL AND NEW.text = '%s')
				EXECUTE FUNCTION fail_reading()
				""".formatted(BREAKS));
	}

	private void repairTheDatabase() {
		this.jdbc.execute("DROP TRIGGER IF EXISTS fail_reading ON inbound_message");
		this.jdbc.execute("DROP FUNCTION IF EXISTS fail_reading()");
	}

	/** A message a request took and never finished, as if the process had stopped. */
	private Long interrupted(String text) {
		InboundMessage stored = this.messages.receive(this.customerId, text);
		assertThat(this.messages.startAttempt(stored.getId(), stored.getVersion())).isTrue();
		return stored.getId();
	}

	private void sweepAfter(Duration elapsed) {
		new InterruptedMessageSweep(this.messages, this.agent, this.properties, Clock.offset(this.clock, elapsed))
			.sweep();
	}

	private Duration pastTheThreshold() {
		return this.properties.recoverAfter().plusMinutes(1);
	}

	private InboundMessage message(Long id) {
		return this.messages.find(id);
	}

	@Test
	void handlesAgainAMessageInterruptedHalfway() {
		breakRecordingTheReading();
		assertThatRuntimeException().isThrownBy(() -> this.agent.receive(this.customerId, BREAKS));
		Long id = this.messages.findAll().get(0).getId();
		assertThat(message(id).getStatus()).isEqualTo(MessageStatus.RECEIVED);
		assertThat(message(id).getHandlingAttempts()).isEqualTo(1);
		repairTheDatabase();

		sweepAfter(this.properties.recoverAfter().minusMinutes(1));
		assertThat(message(id).getStatus()).isEqualTo(MessageStatus.RECEIVED);
		assertThat(message(id).getHandlingAttempts()).isEqualTo(1);

		sweepAfter(pastTheThreshold());
		assertThat(message(id).getStatus()).isEqualTo(MessageStatus.DRAFTED);
		assertThat(message(id).getHandlingAttempts()).isEqualTo(2);
		assertThat(this.reservations.findAll()).hasSize(1);
	}

	@Test
	void givesUpAfterThreeAttemptsAndLeavesItToTheOwner() {
		breakRecordingTheReading();
		assertThatRuntimeException().isThrownBy(() -> this.agent.receive(this.customerId, BREAKS));
		Long id = this.messages.findAll().get(0).getId();

		sweepAfter(pastTheThreshold());
		sweepAfter(pastTheThreshold());
		assertThat(message(id).getStatus()).isEqualTo(MessageStatus.RECEIVED);
		assertThat(message(id).getHandlingAttempts()).isEqualTo(InboundMessage.MAX_HANDLING_ATTEMPTS);

		sweepAfter(pastTheThreshold());

		InboundMessage failed = message(id);
		assertThat(failed.getStatus()).isEqualTo(MessageStatus.NEEDS_OWNER);
		assertThat(failed.getReviewReason()).isEqualTo(ReviewReason.HANDLING_FAILED);
		assertThat(failed.getHandlingAttempts()).isEqualTo(InboundMessage.MAX_HANDLING_ATTEMPTS);
		assertThat(this.messages.findOpen()).extracting(InboundMessage::getId).containsExactly(id);
		assertThat(this.reservations.findAll()).isEmpty();

		sweepAfter(pastTheThreshold());
		assertThat(message(id).getVersion()).isEqualTo(failed.getVersion());
	}

	@Test
	void leavesAloneAMessageTheRequestIsStillHandling() throws Exception {
		CountDownLatch reading = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		this.model.holdsReadingsUntil(reading, release);
		CompletableFuture<InboundMessage> request = CompletableFuture
			.supplyAsync(() -> this.agent.receive(this.customerId, "me guardas 2"));
		assertThat(reading.await(20, TimeUnit.SECONDS)).isTrue();

		sweepAfter(this.properties.recoverAfter().minusMinutes(1));
		release.countDown();

		InboundMessage handled = request.get(20, TimeUnit.SECONDS);
		assertThat(handled.getStatus()).isEqualTo(MessageStatus.DRAFTED);
		assertThat(handled.getHandlingAttempts()).isEqualTo(1);
		assertThat(this.reservations.findAll()).hasSize(1);
		assertThat(this.model.agentCalls()).isEqualTo(1);
	}

	@Test
	void leavesAloneAMessageTheOwnerResolved() {
		Long id = interrupted("me guardas 2");
		this.messages.resolve(id);

		sweepAfter(pastTheThreshold());

		assertThat(message(id).getStatus()).isEqualTo(MessageStatus.RECEIVED);
		assertThat(message(id).getHandlingAttempts()).isEqualTo(1);
		assertThat(this.reservations.findAll()).isEmpty();
		assertThat(this.model.agentCalls()).isZero();
		assertThat(this.messages.startAttempt(id, message(id).getVersion())).isFalse();
	}

	@Test
	void aSweepLeavesAMessageTakenAfterItWasRead() {
		Long id = interrupted("me guardas 2");
		InboundMessage seenBySweep = message(id);
		assertThat(this.messages.startAttempt(id, seenBySweep.getVersion())).isTrue();

		InboundMessage after = this.agent.resume(id, seenBySweep.getVersion());

		assertThat(after.getStatus()).isEqualTo(MessageStatus.RECEIVED);
		assertThat(after.getHandlingAttempts()).isEqualTo(2);
		assertThat(this.model.agentCalls()).isZero();
	}

	@Test
	void ofTheRequestAndTheSweepOnlyOneHandlesIt() throws Exception {
		Long id = interrupted("me guardas 2");
		long version = message(id).getVersion();
		int takers = 4;
		CountDownLatch start = new CountDownLatch(1);
		List<Future<InboundMessage>> results = new ArrayList<>();
		try (ExecutorService pool = Executors.newFixedThreadPool(takers)) {
			for (int i = 0; i < takers; i++) {
				results.add(pool.submit(() -> {
					start.await();
					return this.agent.resume(id, version);
				}));
			}
			start.countDown();
			for (Future<InboundMessage> result : results) {
				result.get(20, TimeUnit.SECONDS);
			}
		}

		assertThat(message(id).getStatus()).isEqualTo(MessageStatus.DRAFTED);
		assertThat(message(id).getHandlingAttempts()).isEqualTo(2);
		assertThat(this.reservations.findAll()).hasSize(1);
		assertThat(this.model.agentCalls()).isEqualTo(1);
	}

	@Test
	void oneMessageThatFailsDoesNotStopTheOthers() {
		breakRecordingTheReading();
		Long breaks = interrupted(BREAKS);
		Long works = interrupted("me guardas 2");

		sweepAfter(pastTheThreshold());

		assertThat(message(breaks).getStatus()).isEqualTo(MessageStatus.RECEIVED);
		assertThat(message(breaks).getHandlingAttempts()).isEqualTo(2);
		assertThat(message(works).getStatus()).isEqualTo(MessageStatus.DRAFTED);
	}

	@Test
	void aClarificationStartsANewRound() {
		this.model.reset();
		this.model.interprets(NO_QUANTITY).thenCalls("askCustomer", "{}");
		Long id = this.agent.receive(this.customerId, "me guardas unas").getId();
		assertThat(message(id).getHandlingAttempts()).isEqualTo(1);

		InboundMessage asked = this.agent.clarify(id, "unas cuantas");

		assertThat(asked.getStatus()).isEqualTo(MessageStatus.AWAITING_CUSTOMER);
		assertThat(asked.getHandlingAttempts()).isEqualTo(1);
	}

}
