package io.github.rosasdev.orderintake.security;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;

import io.github.rosasdev.orderintake.TestcontainersConfiguration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;

/** Every response forbids inline script, other sources and framing (ADR-0008). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PageSecurityHeadersTest {

	@Autowired
	private MockMvc mvc;

	/** A page, a refusal of the API before the key is read, a path that does not exist and health. */
	@ParameterizedTest
	@ValueSource(strings = { "/", "/api/products", "/nothing-here", "/actuator/health" })
	void sendsThePolicyOnEveryResponse(String path) throws Exception {
		this.mvc.perform(get(path).header("Host", "localhost:8080"))
				.andExpect(header().string("Content-Security-Policy",
						"default-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'"))
				.andExpect(header().string("X-Content-Type-Options", "nosniff"));
	}

	/**
	 * Neither falls back to {@code default-src}, so without them an injected {@code <base>} could
	 * move the page's relative URLs and an injected {@code <form>} could send data elsewhere.
	 */
	@Test
	void forbidsABaseAndAnyNativeFormSubmission() throws Exception {
		String policy = this.mvc.perform(get("/index.html").header("Host", "localhost:8080"))
				.andReturn()
				.getResponse()
				.getHeader("Content-Security-Policy");

		assertThat(directives(policy)).containsEntry("base-uri", "'none'").containsEntry("form-action", "'none'");
	}

	/** {@code form-action 'none'} holds only while the page's one form is handled by script. */
	@Test
	void pageSendsNoFormNatively() throws Exception {
		String page = this.mvc.perform(get("/index.html").header("Host", "localhost:8080"))
				.andReturn()
				.getResponse()
				.getContentAsString(StandardCharsets.UTF_8);
		String script = this.mvc.perform(get("/app.js").header("Host", "localhost:8080"))
				.andReturn()
				.getResponse()
				.getContentAsString(StandardCharsets.UTF_8);

		assertThat(page).doesNotContainIgnoringCase(" action=").doesNotContainIgnoringCase("formaction");
		assertThat(script).contains("event.preventDefault()").doesNotContain(".submit()");
	}

	private static Map<String, String> directives(String policy) {
		return Arrays.stream(policy.split(";"))
				.map(String::trim)
				.map(directive -> directive.split("\\s+", 2))
				.collect(Collectors.toMap(parts -> parts[0], parts -> (parts.length > 1) ? parts[1] : ""));
	}

}
