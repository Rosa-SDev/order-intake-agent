package io.github.rosasdev.orderintake.security;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import io.github.rosasdev.orderintake.OrderIntakeAgentApplication;
import io.github.rosasdev.orderintake.TestcontainersConfiguration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Who may reach the REST API, with a {@code MockMvc} that adds no header by itself. The
 * annotation is there only to share the context of the other API tests.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ApiAccessTest {

	@Autowired
	private WebApplicationContext context;

	@Autowired
	private FilterRegistrationBean<ApiAccessFilter> registration;

	@Autowired
	@Qualifier("requestMappingHandlerMapping")
	private RequestMappingHandlerMapping endpoints;

	@Value("${order-intake.api-key}")
	private String apiKey;

	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		this.mvc = MockMvcBuilders.webAppContextSetup(this.context)
				.addFilter(this.registration.getFilter(), this.registration.getUrlPatterns().toArray(String[]::new))
				.build();
	}

	private static MockHttpServletRequestBuilder local(MockHttpServletRequestBuilder request) {
		return request.header("Host", "localhost:8080");
	}

	private MockHttpServletRequestBuilder authorized(MockHttpServletRequestBuilder request) {
		return request.header("X-API-Key", this.apiKey);
	}

	@Test
	void answersALocalClientWithTheKey() throws Exception {
		this.mvc.perform(authorized(local(get("/api/products")))).andExpect(status().isOk());
	}

	@Test
	void refusesARequestWithoutTheKey() throws Exception {
		this.mvc.perform(local(get("/api/products")))
				.andExpect(status().isUnauthorized())
				.andExpect(header().exists("WWW-Authenticate"))
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.detail").value("the X-API-Key header is missing or wrong"));
	}

	@Test
	void refusesAnyOtherKey() throws Exception {
		for (String wrong : List.of("", " ", this.apiKey.substring(1), this.apiKey + "0", this.apiKey.toUpperCase())) {
			this.mvc.perform(local(get("/api/products")).header("X-API-Key", wrong))
					.andExpect(status().isUnauthorized());
		}
	}

	@Test
	void doesNotTakeTheKeyFromTheUrl() throws Exception {
		this.mvc.perform(local(get("/api/products")).param("X-API-Key", this.apiKey))
				.andExpect(status().isUnauthorized());
	}

	/** Every endpoint, so that adding one outside {@code /api} is noticed. */
	@Test
	void protectsEveryEndpointOfTheApplication() throws Exception {
		List<MockHttpServletRequestBuilder> requests = this.endpoints.getHandlerMethods()
				.entrySet()
				.stream()
				.filter(endpoint -> endpoint.getValue()
						.getBeanType()
						.getPackageName()
						.startsWith(OrderIntakeAgentApplication.class.getPackageName()))
				.map(Map.Entry::getKey)
				.flatMap(ApiAccessTest::requests)
				.toList();

		assertThat(requests).hasSizeGreaterThan(20);
		for (MockHttpServletRequestBuilder request : requests) {
			this.mvc.perform(local(request)).andExpect(status().isUnauthorized());
		}
	}

	private static Stream<MockHttpServletRequestBuilder> requests(RequestMappingInfo endpoint) {
		Set<RequestMethod> methods = endpoint.getMethodsCondition().getMethods();
		return endpoint.getPatternValues()
				.stream()
				.flatMap(path -> methods.stream()
						.map(method -> request(HttpMethod.valueOf(method.name()), path.replaceAll("\\{\\w+}", "1"))));
	}

	/** Nothing about what exists is told, and no body is read, before the key. */
	@Test
	void refusesUnknownPathsAndBadBodiesWithoutTheKeyInTheSameWay() throws Exception {
		this.mvc.perform(local(get("/api/nothing-here"))).andExpect(status().isUnauthorized());
		this.mvc.perform(local(get("/api"))).andExpect(status().isUnauthorized());
		this.mvc.perform(local(post("/api/messages")).contentType(MediaType.APPLICATION_JSON).content("{"))
				.andExpect(status().isUnauthorized());
	}

	/** The approval page of this application (ADR-0008). */
	@Test
	void answersAPageOfThisApplicationWithTheKey() throws Exception {
		this.mvc.perform(authorized(local(get("/api/products"))).header("Origin", "http://localhost:8080"))
				.andExpect(status().isOk());
		this.mvc.perform(authorized(local(post("/api/reservations/999999/confirm"))).header("Origin", "http://localhost:8080"))
				.andExpect(status().isNotFound());
	}

	@Test
	void refusesAPageOfThisApplicationWithoutTheKey() throws Exception {
		this.mvc.perform(local(post("/api/reservations/1/confirm")).header("Origin", "http://localhost:8080"))
				.andExpect(status().isUnauthorized());
	}

	/**
	 * What the hole was: a page sending a POST without a body. Any page but this application's own
	 * is refused even if it knew the key, including another port or scheme of the same host.
	 */
	@ParameterizedTest
	@ValueSource(strings = { "https://attacker.example", "http://localhost:3000", "https://localhost:8080",
			"http://127.0.0.1:8080", "http://localhost", "http://localhost:8080.attacker.example",
			"http://localhost:80800", "null" })
	void refusesAnyOtherWebPage(String origin) throws Exception {
		this.mvc.perform(authorized(local(post("/api/reservations/1/confirm"))).header("Origin", origin))
				.andExpect(status().isForbidden())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
	}

	/** A page whose domain resolves to this machine has an origin equal to its Host, and is still refused. */
	@Test
	void refusesAPageOfAnotherHostThatResolvesHere() throws Exception {
		this.mvc.perform(authorized(post("/api/reservations/1/confirm")).header("Host", "attacker.example:8080")
				.header("Origin", "http://attacker.example:8080"))
				.andExpect(status().is(421));
	}

	@Test
	void grantsNoPreflight() throws Exception {
		this.mvc.perform(local(options("/api/products")).header("Origin", "https://attacker.example")
				.header("Access-Control-Request-Method", "POST")
				.header("Access-Control-Request-Headers", "X-API-Key"))
				.andExpect(status().isForbidden())
				.andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "attacker.example", "attacker.example:8080", "localhost.attacker.example:8080" })
	void refusesAnyOtherHost(String host) throws Exception {
		this.mvc.perform(authorized(get("/api/products").header("Host", host))).andExpect(status().is(421));
	}

	@Test
	void refusesARequestWithoutAHost() throws Exception {
		this.mvc.perform(authorized(get("/api/products"))).andExpect(status().is(421));
	}

	@Test
	void leavesHealthOpen() throws Exception {
		this.mvc.perform(get("/actuator/health")).andExpect(status().isOk());
	}

}
