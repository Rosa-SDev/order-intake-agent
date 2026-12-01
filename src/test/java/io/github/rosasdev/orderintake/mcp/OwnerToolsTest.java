package io.github.rosasdev.orderintake.mcp;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import io.github.rosasdev.orderintake.TestcontainersConfiguration;
import io.github.rosasdev.orderintake.batch.Batch;
import io.github.rosasdev.orderintake.batch.BatchRepository;
import io.github.rosasdev.orderintake.customer.Customer;
import io.github.rosasdev.orderintake.customer.CustomerRepository;
import io.github.rosasdev.orderintake.intake.Intent;
import io.github.rosasdev.orderintake.intake.OrderDraft;
import io.github.rosasdev.orderintake.message.MessageService;
import io.github.rosasdev.orderintake.message.ReviewReason;
import io.github.rosasdev.orderintake.product.Product;
import io.github.rosasdev.orderintake.product.ProductRepository;
import io.github.rosasdev.orderintake.reservation.Fulfillment;
import io.github.rosasdev.orderintake.reservation.Reservation;
import io.github.rosasdev.orderintake.reservation.ReservationService;
import io.github.rosasdev.orderintake.reservation.ReservationStatus;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import io.modelcontextprotocol.spec.McpSchema.Tool;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;

/**
 * The tools as a client sees them: over HTTP, with the client of the MCP SDK. Not
 * transactional, because the server runs in other threads and has to see the data.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class OwnerToolsTest {

	private static final String CONTACT = "synthetic-contact-0000";

	private static final List<String> TABLES = List.of("inbound_message", "reservation_event", "reservation", "batch",
			"customer", "product");

	@LocalServerPort
	private int port;

	@MockitoSpyBean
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

	@Autowired
	private JdbcTemplate jdbc;

	private McpSyncClient client;

	private Product product;

	private Batch batch;

	private Long customerId;

	@BeforeEach
	void setUp() {
		deleteAll();
		LocalDate today = LocalDate.now(this.clock);
		this.product = this.products.save(new Product("Vainilla con chips", new BigDecimal("7000")));
		this.batch = this.batches.save(new Batch(this.product, today, today.plusDays(2), 20));
		this.customerId = this.customers.save(new Customer("Customer A", CONTACT)).getId();
		this.client = McpClient
				.sync(HttpClientStreamableHttpTransport.builder("http://localhost:" + this.port).build())
				.build();
		this.client.initialize();
	}

	@AfterEach
	void cleanUp() {
		this.client.close();
		deleteAll();
	}

	private void deleteAll() {
		TABLES.forEach(table -> this.jdbc.update("DELETE FROM " + table));
	}

	private Reservation aDraftFromAMessage(String text) {
		Long id = this.messages.receive(this.customerId, text).getId();
		this.messages.understoodAs(id, Intent.RESERVE, true);
		this.messages.draft(id, new OrderDraft(this.product.getId(), null, 2, null, null, null, null, true, Set.of()));
		return this.messages.find(id).getReservation();
	}

	private CallToolResult call(String tool) {
		return this.client.callTool(CallToolRequest.builder(tool).build());
	}

	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> list(String tool, String field) {
		CallToolResult result = call(tool);
		assertThat(result.isError()).as("%s", result.content()).isNotEqualTo(Boolean.TRUE);
		return (List<Map<String, Object>>) ((Map<String, Object>) result.structuredContent()).get(field);
	}

	private static String text(CallToolResult result) {
		return result.content().stream().map(content -> ((TextContent) content).text()).collect(Collectors.joining());
	}

	/** An exact list, so that publishing one more tool is a decision and not an accident. */
	@Test
	void exposesOnlyTheseToolsAllReadOnlyAndWithoutParameters() {
		List<Tool> tools = this.client.listTools().tools();

		assertThat(tools).extracting(Tool::name)
				.containsExactlyInAnyOrder("list_drafts_awaiting_approval", "list_confirmed_orders",
						"list_open_messages", "list_flavors_on_sale");
		assertThat(tools).allSatisfy(tool -> {
			assertThat(tool.annotations().readOnlyHint()).isTrue();
			assertThat(tool.annotations().destructiveHint()).isFalse();
			assertThat(tool.annotations().openWorldHint()).isFalse();
			assertThat((Map<?, ?>) tool.inputSchema().get("properties")).isEmpty();
		});
		assertThat(this.client.getServerCapabilities().resources()).isNull();
		assertThat(this.client.getServerCapabilities().prompts()).isNull();
	}

	@Test
	void listsTheDraftsNextToTheOriginalMessage() {
		Long id = aDraftFromAMessage("fíame dos y el viernes te cancelo").getId();

		assertThat(list("list_drafts_awaiting_approval", "orders")).singleElement().satisfies(order -> {
			assertThat(order).containsEntry("reservationId", id.intValue())
					.containsEntry("status", "DRAFT")
					.containsEntry("customerAlias", "Customer A")
					.containsEntry("flavor", "Vainilla con chips")
					.containsEntry("quantity", 2)
					.containsEntry("total", 14000)
					.containsEntry("paymentStatus", "PENDING")
					.doesNotContainKeys("location", "paymentMethod");
			assertThat(order.get("originalMessage")).isEqualTo(
					Map.of("text", "fíame dos y el viernes te cancelo", "creditRequested", true));
			assertThat((String) order.get("createdAt")).endsWith("-05:00");
		});
	}

	/** Clients that ignore structured results read the same data as text. */
	@Test
	void givesTheSameDataAsText() {
		aDraftFromAMessage("me guardas 2");

		assertThat(text(call("list_drafts_awaiting_approval"))).contains("me guardas 2");
	}

	@Test
	void listsADraftCreatedByHandWithoutAMessage() {
		this.reservations.createDraft(this.batch.getId(), this.customerId, 1);

		assertThat(list("list_drafts_awaiting_approval", "orders")).singleElement()
				.satisfies(order -> assertThat(order).doesNotContainKey("originalMessage"));
	}

	@Test
	void movesAnApprovedOrderToTheConfirmedOnesUntilItIsDelivered() {
		Long id = aDraftFromAMessage("me guardas 2").getId();
		assertThat(list("list_confirmed_orders", "orders")).isEmpty();

		this.reservations.confirm(id);
		this.reservations.arrangeFulfillment(id, Fulfillment.DELIVERY, "bloque 33", "a las 11");

		assertThat(list("list_drafts_awaiting_approval", "orders")).isEmpty();
		assertThat(list("list_confirmed_orders", "orders")).singleElement()
				.satisfies(order -> assertThat(order).containsEntry("status", "CONFIRMED")
						.containsEntry("fulfillment", "DELIVERY")
						.containsEntry("location", "bloque 33")
						.containsEntry("timeWindow", "a las 11"));

		this.reservations.deliver(id);

		assertThat(list("list_confirmed_orders", "orders")).isEmpty();
	}

	@Test
	void listsWhatWasNotReadAsAnOrderUntilResolved() {
		Long id = this.messages.receive(this.customerId, "ya te transferí").getId();
		this.messages.leaveToOwner(id, ReviewReason.NOT_AN_ORDER);

		assertThat(list("list_open_messages", "messages")).singleElement()
				.satisfies(message -> assertThat(message).containsEntry("text", "ya te transferí")
						.containsEntry("status", "NEEDS_OWNER")
						.containsEntry("reviewReason", "NOT_AN_ORDER")
						.doesNotContainKeys("intent", "reservationId"));

		this.messages.resolve(id);

		assertThat(list("list_open_messages", "messages")).isEmpty();
	}

	@Test
	void listsFlavorsWithWhatIsLeftAndWithoutTheDiscontinuedOnes() {
		Product discontinued = new Product("Red Velvet", new BigDecimal("6000"));
		discontinued.deactivate();
		this.products.save(discontinued);
		aDraftFromAMessage("me guardas 2");

		assertThat(list("list_flavors_on_sale", "flavors")).containsExactly(
				Map.of("name", "Vainilla con chips", "unitPrice", 7000, "unitsAvailable", 18));
	}

	@Test
	void neverShowsAContact() {
		aDraftFromAMessage("me guardas 2");
		this.reservations.confirm(aDraftFromAMessage("otras 2").getId());

		this.client.listTools().tools()
				.forEach(tool -> assertThat(text(call(tool.name()))).doesNotContain(CONTACT));
	}

	/** Compares the rows with the transaction that last wrote each, so not even a rewrite goes unseen. */
	@Test
	void callingEveryToolChangesNoRow() {
		aDraftFromAMessage("me guardas 2");
		this.reservations.confirm(aDraftFromAMessage("otras 2").getId());
		this.messages.receive(this.customerId, "ya te transferí");
		List<Map<String, Object>> before = everyRow();

		this.client.listTools().tools().forEach(tool -> assertThat(call(tool.name()).isError()).isNotEqualTo(true));

		assertThat(before).isNotEmpty();
		assertThat(everyRow()).isEqualTo(before);
	}

	private List<Map<String, Object>> everyRow() {
		return TABLES.stream()
				.flatMap(table -> this.jdbc
						.queryForList("SELECT '" + table + "' AS source, xmin::text AS written_by, t::text AS row FROM "
								+ table + " t ORDER BY id")
						.stream())
				.toList();
	}

	/** A tool that did confirm orders, by mistake or not: the database refuses. */
	@Test
	void theDatabaseRefusesAToolThatWrites() {
		Long id = aDraftFromAMessage("me guardas 2").getId();
		AtomicReference<Throwable> refusal = new AtomicReference<>();
		doAnswer(invocation -> {
			try {
				this.reservations.confirm(id);
				return List.of();
			}
			catch (RuntimeException ex) {
				refusal.set(NestedExceptionUtils.getMostSpecificCause(ex));
				throw ex;
			}
		}).when(this.messages).findPendingDrafts();

		CallToolResult result = call("list_drafts_awaiting_approval");

		assertThat(refusal.get()).hasMessageContaining("read-only transaction");
		assertThat(this.reservations.find(id).getStatus()).isEqualTo(ReservationStatus.DRAFT);
		assertThat(this.reservations.history(id)).hasSize(1);
		assertThat(result.isError()).isTrue();
		assertThat(text(result)).contains("could not be read").doesNotContainIgnoringCase("insert");
	}

}
