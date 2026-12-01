package io.github.rosasdev.orderintake.product;

import java.math.BigDecimal;
import java.util.List;

import io.github.rosasdev.orderintake.shared.ResourceNotFoundException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The catalog of flavors.
 */
@Service
@Transactional
public class ProductService {

	private final ProductRepository products;

	public ProductService(ProductRepository products) {
		this.products = products;
	}

	public Product register(String name, BigDecimal unitPrice) {
		return this.products.save(new Product(name, unitPrice));
	}

	/**
	 * Sets a new price for future reservations. Existing reservations keep the price they
	 * froze, so no total or debt moves.
	 */
	public Product changePrice(Long productId, BigDecimal unitPrice) {
		Product product = require(productId);
		product.changePrice(unitPrice);
		return product;
	}

	/** Takes a flavor out of the catalog. Products are never deleted. */
	public Product deactivate(Long productId) {
		Product product = require(productId);
		product.deactivate();
		return product;
	}

	@Transactional(readOnly = true)
	public Product find(Long productId) {
		return require(productId);
	}

	@Transactional(readOnly = true)
	public List<Product> findAll() {
		return this.products.findAll();
	}

	@Transactional(readOnly = true)
	public List<Product> findActive() {
		return this.products.findByActiveTrue();
	}

	private Product require(Long productId) {
		return this.products.findById(productId)
				.orElseThrow(() -> new ResourceNotFoundException("product", productId));
	}

}
