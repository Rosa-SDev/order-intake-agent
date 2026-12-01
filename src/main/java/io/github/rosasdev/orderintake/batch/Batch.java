package io.github.rosasdev.orderintake.batch;

import java.time.LocalDate;

import io.github.rosasdev.orderintake.product.Product;
import io.github.rosasdev.orderintake.shared.DomainRuleViolationException;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * One baked batch of a single flavor, sold over one or more days until it runs out or is
 * no longer fresh.
 *
 * <p>{@code sellableUntil} is inclusive: the batch can still be sold on that date, and is
 * expired from the following day onwards. The current date is always passed in rather
 * than read from the system clock, so the rules can be tested without freezing time.
 *
 * <p>Held and delivered units live in reservations, which do not exist yet. Until they do,
 * the methods that need them take them as parameters; a service will then supply them from
 * the reservation repository.
 */
@Entity
@Table(name = "batch")
public class Batch {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "product_id", nullable = false)
	private Product product;

	@Column(name = "baked_on", nullable = false)
	private LocalDate bakedOn;

	@Column(name = "sellable_until", nullable = false)
	private LocalDate sellableUntil;

	@Column(nullable = false)
	private int quantity;

	@Column(name = "written_off", nullable = false)
	private int writtenOff;

	/**
	 * Guards stock holds against concurrent reservations. Creating a reservation does not
	 * change this row, so the service bumps this column on purpose to make two overlapping
	 * holds collide; see {@code BatchRepository.findForStockHoldById}.
	 */
	@Version
	@Column(nullable = false)
	private long version;

	protected Batch() {
		// for Hibernate
	}

	public Batch(Product product, LocalDate bakedOn, LocalDate sellableUntil, int quantity) {
		if (product == null) {
			throw new IllegalArgumentException("batch must belong to a product");
		}
		if (bakedOn == null) {
			throw new IllegalArgumentException("bakedOn must not be null");
		}
		if (sellableUntil == null) {
			throw new IllegalArgumentException("sellableUntil must not be null");
		}
		if (sellableUntil.isBefore(bakedOn)) {
			throw new IllegalArgumentException(
					"sellableUntil " + sellableUntil + " must not be before bakedOn " + bakedOn);
		}
		if (quantity <= 0) {
			throw new IllegalArgumentException("quantity must be greater than zero, but was " + quantity);
		}
		this.product = product;
		this.bakedOn = bakedOn;
		this.sellableUntil = sellableUntil;
		this.quantity = quantity;
		this.writtenOff = 0;
	}

	/**
	 * Whether the batch can no longer be sold on the given date. {@code sellableUntil} is
	 * inclusive, so the batch is not expired on that date itself.
	 */
	public boolean isExpiredOn(LocalDate today) {
		if (today == null) {
			throw new IllegalArgumentException("today must not be null");
		}
		return today.isAfter(this.sellableUntil);
	}

	/**
	 * Units that can still be promised to someone: the batch size minus the units held by
	 * drafts and confirmations, minus the units already delivered, minus the units written
	 * off.
	 *
	 * <p>The result is plain arithmetic and is not clamped at zero, so an inconsistency in
	 * the inputs surfaces as a negative number instead of being silently hidden.
	 */
	public int available(int heldUnits, int deliveredUnits) {
		requireNotNegative(heldUnits, "heldUnits");
		requireNotNegative(deliveredUnits, "deliveredUnits");
		return this.quantity - heldUnits - deliveredUnits - this.writtenOff;
	}

	/**
	 * Records unsold units of an expired batch as a loss.
	 *
	 * <p>Only free units can be written off, never units still held by a draft or a
	 * confirmed reservation: writing those off would leave {@link #available} negative, so
	 * those reservations have to be released or delivered first.
	 *
	 * @throws DomainRuleViolationException if the batch is still sellable, or if more units
	 * are written off than are free
	 */
	public void writeOff(int units, int heldUnits, int deliveredUnits, LocalDate today) {
		if (units <= 0) {
			throw new IllegalArgumentException("units to write off must be greater than zero, but was " + units);
		}
		if (!isExpiredOn(today)) {
			throw new DomainRuleViolationException("batch is sellable until " + this.sellableUntil
					+ ", so no units can be written off on " + today);
		}
		int free = available(heldUnits, deliveredUnits);
		if (units > free) {
			throw new DomainRuleViolationException("cannot write off " + units + " units because only " + free
					+ " are free; release or deliver the held reservations first");
		}
		this.writtenOff += units;
	}

	private static void requireNotNegative(int value, String name) {
		if (value < 0) {
			throw new IllegalArgumentException(name + " must not be negative, but was " + value);
		}
	}

	public Long getId() {
		return this.id;
	}

	public Product getProduct() {
		return this.product;
	}

	public LocalDate getBakedOn() {
		return this.bakedOn;
	}

	public LocalDate getSellableUntil() {
		return this.sellableUntil;
	}

	public int getQuantity() {
		return this.quantity;
	}

	public int getWrittenOff() {
		return this.writtenOff;
	}

	public long getVersion() {
		return this.version;
	}

}
