package io.github.rosasdev.orderintake;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcBuilderCustomizer;
import org.springframework.context.annotation.Bean;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Makes {@code MockMvc} a legitimate client, so that the tests of the API are about the API.
 * Who is refused is tested in {@code ApiAccessTest}.
 */
@TestConfiguration(proxyBeanMethods = false)
public class ApiClientConfiguration {

	@Bean
	MockMvcBuilderCustomizer legitimateClient(@Value("${order-intake.api-key}") String apiKey) {
		return builder -> builder
				.defaultRequest(get("/").header("Host", "localhost:8080").header("X-API-Key", apiKey));
	}

}
