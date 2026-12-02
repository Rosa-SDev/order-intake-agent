package io.github.rosasdev.orderintake.mcp;

import io.github.rosasdev.orderintake.TestcontainersConfiguration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Who may reach the MCP endpoint, request by request. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class McpTransportSecurityTest {

	@Autowired
	private MockMvc mvc;

	@Autowired
	private Environment environment;

	private static MockHttpServletRequestBuilder ping(String host) {
		return post("/mcp").header("Host", host)
				.contentType(MediaType.APPLICATION_JSON)
				.accept(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM)
				.content("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}");
	}

	@ParameterizedTest
	@ValueSource(strings = { "localhost", "localhost:8080", "127.0.0.1:8080", "[::1]:8080" })
	void answersAClientOnThisMachine(String host) throws Exception {
		this.mvc.perform(ping(host)).andExpect(status().isOk());
	}

	@ParameterizedTest
	@ValueSource(strings = { "attacker.example", "attacker.example:8080", "localhost.attacker.example:8080" })
	void refusesAnyOtherHost(String host) throws Exception {
		this.mvc.perform(ping(host)).andExpect(status().is(421));
	}

	/** Even the approval page of this application: no page is an MCP client (ADR-0008). */
	@ParameterizedTest
	@ValueSource(strings = { "https://attacker.example", "http://localhost:3000", "http://localhost:8080", "null" })
	void refusesAnyWebPage(String origin) throws Exception {
		this.mvc.perform(ping("localhost:8080").header("Origin", origin)).andExpect(status().isForbidden());
	}

	@Test
	void offersNoStreamToListenTo() throws Exception {
		this.mvc.perform(get("/mcp").header("Host", "localhost:8080")).andExpect(status().isMethodNotAllowed());
	}

	@Test
	void listensOnTheLoopbackAddress() {
		assertThat(this.environment.getProperty("server.address")).isEqualTo("127.0.0.1");
	}

}
