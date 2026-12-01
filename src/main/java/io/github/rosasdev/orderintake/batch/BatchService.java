package io.github.rosasdev.orderintake.batch;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import io.github.rosasdev.orderintake.product.Product;
import io.github.rosasdev.orderintake.product.ProductRepository;
import io.github.rosasdev.orderintake.reservation.ReservationRepository;
import io.github.rosasdev.orderintake.reservation.ReservationStatus;
import io.github.rosasdev.orderintake.shared.ResourceNotFoundException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Registers batches, reports what is available and records write-offs.
 *
 * <p>The held and delivered totals a batch needs are read from the reservations, so this
 * class is where business rule 1 and business rule 6 are actually wired together. The
 * arithmetic and the guards stay in {@link Batch}.
 */
@Service
@Transactional
public class BatchService {

	private final BatchRepository batches;

	private final ProductRepository products;

	private final ReservationRepository reservations;

	private final Clock clock;

	public BatchService(BatchRepository batches, ProductRepository products, ReservationRepository reservations,
			Clock clock) {
		this.batches = batches;
		this.products = products;
		this.reservations = reservations;
		this.clock = clock;
	}

	public Batch register(Long productId, LocalDate bakedOn, LocalDate sellableUntil, int quantity) {
		Product product = this.products.findById(productId)
				.orElseThrow(() -> new ResourceNotFoundException("product", productId));
		return this.batches.save(new Batch(product, bakedOn, sellableUntil, quantity));
	}

	/**
	 * Units nobody has been promised yet, per business rule 1.
	 */
	@Transactional(readOnly = true)
	public int availability(Long batchId) {
		Batch batch = require(batchId);
		return batch.available(heldUnits(batchId), deliveredUnits(batchId));
	}

	/**
	 * Records unsold units of an expired batch as a loss, per business rule 6.
	 *
	 * <p>The limit is what is free, not what is unsold: units a draft or a confirmed
	 * reservation still holds cannot be written off, because availability would then go
	 * negative. Those reservations have to be released or delivered first.
	 */
	public Batch writeOff(Long batchId, int units) {
		Batch batch = require(batchId);
		batch.writeOff(units, heldUnits(batchId), deliveredUnits(batchId), today());
		return batch;
	}

	@Transactional(readOnly = true)
	public Batch find(Long batchId) {
		return require(batchId);
	}

	@Transactional(readOnly = true)
	public List<Batch> findAll() {
		return this.batches.findAll();
	}

	private int heldUnits(Long batchId) {
		return this.reservations.sumQuantityByBatch(batchId, ReservationStatus.holdingStock());
	}

	private int deliveredUnits(Long batchId) {
		return this.reservations.sumQuantityByBatch(batchId, Set.of(ReservationStatus.DELIVERED));
	}

	private Batch require(Long batchId) {
		return this.batches.findById(batchId).orElseThrow(() -> new ResourceNotFoundException("batch", batchId));
	}

	private LocalDate today() {
		return LocalDate.now(this.clock);
	}

}
