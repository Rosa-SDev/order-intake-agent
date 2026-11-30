package io.github.rosasdev.orderintake.product;

import java.math.BigDecimal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * A cookie flavor that can be baked and sold.
 *
 * <p>Prices are whole Colombian pesos, held as a {@link BigDecimal} with scale zero:
 * exact decimal arithmetic, which binary floating point cannot provide, and no invented
 * subunit, which COP does not use.
 *
 * <p>A discontinued flavor is deactivated, never deleted, so batches and reservations
 * that refer to it keep their history and their frozen prices.
 */
@Entity
@Table(name = "product")
public class Product {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, length = 80)
	private String name;

	@Column(name = "unit_price", nullable = false, precision = 12, scale = 0)
	private BigDecimal unitPrice;

	@Column(nullable = false)
	private boolean active;

	protected Product() {
		// for Hibernate
	}

	public Product(String name, BigDecimal unitPrice) {
		this.name = requireName(name);
		this.unitPrice = requirePrice(unitPrice);
		this.active = true;
	}

	/**
	 * Sets a new price for future reservations. Reservations already created keep the
	 * price they froze, so this never changes an existing total or debt.
	 */
	public void changePrice(BigDecimal newPrice) {
		this.unitPrice = requirePrice(newPrice);
	}

	/**
	 * Takes the flavor out of the catalog. Calling this on an inactive product has no
	 * effect.
	 */
	public void deactivate() {
		this.active = false;
	}

	private static String requireName(String name) {
		if (name == null || name.isBlank()) {
			throw new IllegalArgumentException("product name must not be blank");
		}
		String stripped = name.strip();
		if (stripped.length() > 80) {
			throw new IllegalArgumentException("product name must be at most 80 characters, but was " + stripped.length());
		}
		return stripped;
	}

	private static BigDecimal requirePrice(BigDecimal price) {
		if (price == null) {
			throw new IllegalArgumentException("unit price must not be null");
		}
		if (price.signum() <= 0) {
			throw new IllegalArgumentException("unit price must be greater than zero, but was " + price);
		}
		if (price.stripTrailingZeros().scale() > 0) {
			throw new IllegalArgumentException("unit price must be a whole number of pesos, but was " + price);
		}
		return price.setScale(0);
	}

	public Long getId() {
		return this.id;
	}

	public String getName() {
		return this.name;
	}

	public BigDecimal getUnitPrice() {
		return this.unitPrice;
	}

	public boolean isActive() {
		return this.active;
	}

}
