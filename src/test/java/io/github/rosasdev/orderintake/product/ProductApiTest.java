package io.github.rosasdev.orderintake.product;

import java.math.BigDecimal;

import io.github.rosasdev.orderintake.TestcontainersConfiguration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The catalog endpoints over HTTP, including the status codes each kind of failure maps to.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class ProductApiTest {

	@Autowired
	private MockMvc mvc;

	@Autowired
	private ProductService products;

	private Long givenAProduct() {
		return this.products.register("Vanilla with chocolate chips", new BigDecimal("7000")).getId();
	}

	@Test
	void registersAFlavourAndPointsAtIt() throws Exception {
		this.mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"Chocolate\",\"unitPrice\":7000}"))
				.andExpect(status().isCreated())
				.andExpect(header().exists("Location"))
				.andExpect(jsonPath("$.id").isNumber())
				.andExpect(jsonPath("$.name").value("Chocolate"))
				.andExpect(jsonPath("$.unitPrice").value(7000))
				.andExpect(jsonPath("$.active").value(true));
	}

	@Test
	void listsTheCatalogAndCanHideDiscontinuedFlavours() throws Exception {
		Long active = givenAProduct();
		Long discontinued = this.products.register("Red Velvet", new BigDecimal("6000")).getId();
		this.products.deactivate(discontinued);

		this.mvc.perform(get("/api/products")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
		this.mvc.perform(get("/api/products").param("activeOnly", "true"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(1))
				.andExpect(jsonPath("$[0].id").value(active));
	}

	@Test
	void changesThePrice() throws Exception {
		Long id = givenAProduct();

		this.mvc.perform(patch("/api/products/{id}", id).contentType(MediaType.APPLICATION_JSON)
				.content("{\"unitPrice\":9000}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.unitPrice").value(9000));
	}

	@Test
	void deactivatesAFlavourInsteadOfDeletingIt() throws Exception {
		Long id = givenAProduct();

		this.mvc.perform(patch("/api/products/{id}", id).contentType(MediaType.APPLICATION_JSON)
				.content("{\"active\":false}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.active").value(false));

		this.mvc.perform(get("/api/products/{id}", id)).andExpect(status().isOk());
	}

	@Test
	void rejectsABlankNameOrAMissingPriceWithFieldLevelDetail() throws Exception {
		this.mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"  \"}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.title").value("Invalid request"))
				.andExpect(jsonPath("$.errors.name").exists())
				.andExpect(jsonPath("$.errors.unitPrice").exists());
	}

	@Test
	void rejectsAPriceThatIsNotGreaterThanZero() throws Exception {
		this.mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"Chocolate\",\"unitPrice\":0}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.unitPrice").exists());
	}

	/** The entity guard reaching the API: NUMERIC(12,0) would have rounded this silently. */
	@Test
	void rejectsAPriceWithCents() throws Exception {
		this.mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"Chocolate\",\"unitPrice\":7000.50}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("whole number of pesos")));
	}

	@Test
	void rejectsAnEmptyPatch() throws Exception {
		Long id = givenAProduct();

		this.mvc.perform(patch("/api/products/{id}", id).contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("nothing to update")));
	}

	@Test
	void rejectsReactivationBecauseItIsNotSpecifiedYet() throws Exception {
		Long id = givenAProduct();
		this.products.deactivate(id);

		this.mvc.perform(patch("/api/products/{id}", id).contentType(MediaType.APPLICATION_JSON)
				.content("{\"active\":true}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("not supported")));
	}

	@Test
	void rejectsUnreadableJson() throws Exception {
		this.mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON).content("{not json"))
				.andExpect(status().isBadRequest());
	}

	@Test
	void answersNotFoundForAFlavourThatDoesNotExist() throws Exception {
		this.mvc.perform(get("/api/products/{id}", 9999))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.title").value("Not found"));
	}

}
