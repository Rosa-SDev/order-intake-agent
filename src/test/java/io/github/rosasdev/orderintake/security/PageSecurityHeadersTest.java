package io.github.rosasdev.orderintake.security;

import io.github.rosasdev.orderintake.TestcontainersConfiguration;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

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
				.andExpect(header().string("Content-Security-Policy", "default-src 'self'; frame-ancestors 'none'"))
				.andExpect(header().string("X-Content-Type-Options", "nosniff"));
	}

}
