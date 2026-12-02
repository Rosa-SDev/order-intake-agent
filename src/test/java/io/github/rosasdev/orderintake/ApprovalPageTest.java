package io.github.rosasdev.orderintake;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import io.github.rosasdev.orderintake.batch.Batch;
import io.github.rosasdev.orderintake.batch.BatchRepository;
import io.github.rosasdev.orderintake.customer.Customer;
import io.github.rosasdev.orderintake.customer.CustomerRepository;
import io.github.rosasdev.orderintake.intake.Intent;
import io.github.rosasdev.orderintake.intake.OrderDraft;
import io.github.rosasdev.orderintake.message.MessageService;
import io.github.rosasdev.orderintake.product.Product;
import io.github.rosasdev.orderintake.product.ProductRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The approval page (ADR-0008): served by the application, with no inline script and nothing that
 * turns customer text into markup.
 *
 * <p>This runs no browser. It checks the two halves a browser would join: the API hands over a
 * hostile message exactly as written, as JSON that cannot be run as script, and the page has no
 * way to read it as HTML. Under the content security policy, an inline handler would not run even
 * if one slipped through.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class ApprovalPageTest {

	/** Synthetic. A tag that runs as soon as it is parsed, and one that runs on an event. */
	static final String HOSTILE_TEXT = "llévame 2 al bloque 20 <script>alert('confirm all')</script>"
			+ " <img src=x onerror=\"fetch('/api/reservations/1/confirm',{method:'POST'})\">";

	static final String HOSTILE_ALIAS = "<b onmouseover=alert(1)>Customer B</b>";

	/** Every way of handing a string to the browser's HTML parser, or to the script engine. */
	private static final List<String> HTML_SINKS = List.of("innerHTML", "outerHTML", "insertAdjacentHTML",
			"document.write", "createContextualFragment", "DOMParser", "srcdoc", "eval(", "new Function",
			"setTimeout('", "setTimeout(\"", "javascript:");

	@Autowired
	private MockMvc mvc;

	@Autowired
	private MessageService messages;

	@Autowired
	private ProductRepository products;

	@Autowired
	private BatchRepository batches;

	@Autowired
	private CustomerRepository customers;

	@Autowired
	private Clock clock;

	private String served(String path) throws Exception {
		return this.mvc.perform(get(path))
				.andExpect(status().isOk())
				.andReturn()
				.getResponse()
				.getContentAsString(StandardCharsets.UTF_8);
	}

	@Test
	void isTheHomePageOfTheApplication() throws Exception {
		this.mvc.perform(get("/")).andExpect(forwardedUrl("index.html"));
		this.mvc.perform(get("/index.html")).andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML));
		this.mvc.perform(get("/app.js")).andExpect(content().contentTypeCompatibleWith("text/javascript"));
	}

	@Test
	void hasNoInlineScriptOrStyle() throws Exception {
		String page = served("/index.html");

		assertThat(Pattern.compile("<script(?![^>]*\\ssrc=)[^>]*>", Pattern.CASE_INSENSITIVE).matcher(page).find())
				.as("a script element without src").isFalse();
		assertThat(Pattern.compile("\\son\\w+\\s*=", Pattern.CASE_INSENSITIVE).matcher(page).find())
				.as("an inline event handler").isFalse();
		assertThat(page).doesNotContainIgnoringCase(" style=").doesNotContainIgnoringCase("<style");
		assertThat(page).contains("<script type=\"module\" src=\"app.js\"></script>");
	}

	@Test
	void neverTurnsTextIntoMarkup() throws Exception {
		String script = served("/app.js");

		assertThat(HTML_SINKS).allSatisfy(sink -> assertThat(script).doesNotContain(sink));
		assertThat(script).contains("node.textContent = String(text)");
	}

	@Test
	void handsOverAHostileMessageExactlyAsWritten() throws Exception {
		LocalDate today = LocalDate.now(this.clock);
		Product product = this.products.save(new Product("Vainilla con chips", new BigDecimal("7000")));
		this.batches.save(new Batch(product, today, today.plusDays(2), 20));
		Long customer = this.customers.save(new Customer(HOSTILE_ALIAS, null)).getId();

		Long drafted = this.messages.receive(customer, HOSTILE_TEXT).getId();
		this.messages.understoodAs(drafted, Intent.RESERVE, false);
		this.messages.draft(drafted, new OrderDraft(product.getId(), null, 2, null, null, null, null, false, Set.of()));
		Long inInbox = this.messages.receive(customer, HOSTILE_TEXT).getId();

		this.mvc.perform(get("/api/approvals"))
				.andExpect(status().isOk())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
				.andExpect(header().string("X-Content-Type-Options", "nosniff"))
				.andExpect(jsonPath("$[0].customerAlias").value(HOSTILE_ALIAS))
				.andExpect(jsonPath("$[0].originalMessage.text").value(HOSTILE_TEXT));
		this.mvc.perform(get("/api/messages/" + inInbox))
				.andExpect(status().isOk())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
				.andExpect(jsonPath("$.text").value(HOSTILE_TEXT));
	}

}
