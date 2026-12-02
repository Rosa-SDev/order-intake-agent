package io.github.rosasdev.orderintake.agent;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import io.github.rosasdev.orderintake.TestcontainersConfiguration;
import io.github.rosasdev.orderintake.batch.Batch;
import io.github.rosasdev.orderintake.batch.BatchRepository;
import io.github.rosasdev.orderintake.customer.Customer;
import io.github.rosasdev.orderintake.customer.CustomerRepository;
import io.github.rosasdev.orderintake.message.MessageService;
import io.github.rosasdev.orderintake.product.Product;
import io.github.rosasdev.orderintake.product.ProductService;
import io.github.rosasdev.orderintake.reservation.ReservationService;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A message the sender delivers twice, as a channel does when it is not acknowledged in time
 * (ADR-0009). Not transactional, so that each request commits as it would in production.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({ TestcontainersConfiguration.class, OrderAgentTest.ScriptedModelConfiguration.class })
class RepeatedMessageTest {

	private static final String TWO_VANILLA = "{\"intent\":\"RESERVE\",\"quantity\":2,\"creditRequested\":false}";

	private static final String TWO_VANILLA_ARGUMENTS = "{\"product\":\"Vainilla con chips\",\"quantity\":2}";

	@Autowired
	private MockMvc mvc;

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
		for (String table : List.of("inbound_message", "reservation_event", "reservation", "batch", "customer",
				"product")) {
			this.jdbc.update("DELETE FROM " + table);
		}
	}

	private ResultActions send(String body) throws Exception {
		return this.mvc.perform(post("/api/messages").contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private String withId(String externalId) {
		return "{\"customerId\":" + this.customerId + ",\"text\":\"me guardas 2\",\"externalId\":\"" + externalId
				+ "\"}";
	}

	@Test
	void aMessageSentTwiceHoldsStockOnce() throws Exception {
		send(withId("demo:1")).andExpect(status().isCreated())
			.andExpect(jsonPath("$.status").value("DRAFTED"))
			.andExpect(jsonPath("$.externalId").value("demo:1"));

		send(withId("demo:1")).andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("DRAFTED"))
			.andExpect(jsonPath("$.id").value(this.messages.findAll().get(0).getId()));

		assertThat(this.messages.findAll()).hasSize(1);
		assertThat(this.reservations.findAll()).hasSize(1);
		assertThat(this.model.agentCalls()).isEqualTo(1);
	}

	@Test
	void aMessageSentTwiceAtOnceHoldsStockOnce() throws Exception {
		int senders = 4;
		CountDownLatch start = new CountDownLatch(1);
		List<Future<Integer>> answers = new ArrayList<>();
		try (ExecutorService pool = Executors.newFixedThreadPool(senders)) {
			Callable<Integer> sender = () -> {
				start.await();
				return send(withId("demo:2")).andReturn().getResponse().getStatus();
			};
			for (int i = 0; i < senders; i++) {
				answers.add(pool.submit(sender));
			}
			start.countDown();
			List<Integer> statuses = new ArrayList<>();
			for (Future<Integer> answer : answers) {
				statuses.add(answer.get());
			}
			assertThat(statuses).containsOnly(200, 201).containsOnlyOnce(201);
		}

		assertThat(this.messages.findAll()).hasSize(1);
		assertThat(this.reservations.findAll()).hasSize(1);
	}

	@Test
	void theSameIdWithSpacesAroundIsTheSameMessage() throws Exception {
		send(withId("demo:3")).andExpect(status().isCreated());

		send(withId(" demo:3 ")).andExpect(status().isOk());

		assertThat(this.reservations.findAll()).hasSize(1);
	}

	@Test
	void refusesTheSameIdForAnotherMessage() throws Exception {
		send(withId("demo:4")).andExpect(status().isCreated());
		Long otherCustomer = this.customers.save(new Customer("Customer B", null)).getId();

		send("{\"customerId\":" + otherCustomer + ",\"text\":\"me guardas 2\",\"externalId\":\"demo:4\"}")
			.andExpect(status().isConflict());
		send("{\"customerId\":" + this.customerId + ",\"text\":\"me guardas 3\",\"externalId\":\"demo:4\"}")
			.andExpect(status().isConflict());

		assertThat(this.messages.findAll()).hasSize(1);
	}

	@Test
	void acceptsAnIdWithALineBreakInIt() throws Exception {
		send(withId("demo:5\\nsegunda")).andExpect(status().isCreated());
	}

	@Test
	void withoutAnIdEveryMessageIsNew() throws Exception {
		String body = "{\"customerId\":" + this.customerId + ",\"text\":\"me guardas 2\"}";

		send(body).andExpect(status().isCreated()).andExpect(jsonPath("$.externalId").value(nullValue()));
		send(body).andExpect(status().isCreated());

		assertThat(this.reservations.findAll()).hasSize(2);
	}

	@Test
	void refusesABlankOrOverlongId() throws Exception {
		send(withId("  ")).andExpect(status().isBadRequest());
		send(withId("x".repeat(129))).andExpect(status().isBadRequest());

		assertThat(this.messages.findAll()).isEmpty();
	}

}
