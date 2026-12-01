package io.github.rosasdev.orderintake.product;

import java.math.BigDecimal;
import java.net.URI;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The catalog endpoints.
 *
 * <p>Requests and responses are records declared here rather than in a separate package:
 * they are the shape of these endpoints and nothing else uses them, so keeping them next
 * to the methods they belong to makes the contract readable in one place. They are also
 * what keeps the entities out of the API, so renaming a field cannot silently change the
 * JSON.
 */
@RestController
@RequestMapping("/api/products")
class ProductController {

	private final ProductService products;

	ProductController(ProductService products) {
		this.products = products;
	}

	@PostMapping
	ResponseEntity<ProductResponse> register(@Valid @RequestBody RegisterProductRequest request) {
		Product product = this.products.register(request.name(), request.unitPrice());
		return ResponseEntity.created(URI.create("/api/products/" + product.getId()))
				.body(ProductResponse.of(product));
	}

	@GetMapping
	List<ProductResponse> list(@RequestParam(defaultValue = "false") boolean activeOnly) {
		List<Product> found = activeOnly ? this.products.findActive() : this.products.findAll();
		return found.stream().map(ProductResponse::of).toList();
	}

	@GetMapping("/{id}")
	ProductResponse find(@PathVariable Long id) {
		return ProductResponse.of(this.products.find(id));
	}

	/**
	 * Changes the price, deactivates the flavor, or both.
	 *
	 * <p>Reactivation is not offered: {@code docs/domain-model.md} describes this endpoint
	 * as "change price or deactivate", and bringing a flavor back has not been specified
	 * yet, so {@code active: true} is refused rather than guessed at.
	 */
	@PatchMapping("/{id}")
	ProductResponse update(@PathVariable Long id, @Valid @RequestBody UpdateProductRequest request) {
		if (request.isEmpty()) {
			throw new IllegalArgumentException("nothing to update: provide unitPrice, active, or both");
		}
		if (Boolean.TRUE.equals(request.active())) {
			throw new IllegalArgumentException("reactivating a product is not supported; only deactivation is");
		}
		Product product = this.products.find(id);
		if (request.unitPrice() != null) {
			product = this.products.changePrice(id, request.unitPrice());
		}
		if (Boolean.FALSE.equals(request.active())) {
			product = this.products.deactivate(id);
		}
		return ProductResponse.of(product);
	}

	record RegisterProductRequest(@NotBlank @Size(max = 80) String name,
			@NotNull @Positive BigDecimal unitPrice) {
	}

	/** Every field is optional, as a PATCH should be, but not all of them at once. */
	record UpdateProductRequest(@Positive BigDecimal unitPrice, Boolean active) {

		boolean isEmpty() {
			return this.unitPrice == null && this.active == null;
		}

	}

	record ProductResponse(Long id, String name, BigDecimal unitPrice, boolean active) {

		static ProductResponse of(Product product) {
			return new ProductResponse(product.getId(), product.getName(), product.getUnitPrice(),
					product.isActive());
		}

	}

}
