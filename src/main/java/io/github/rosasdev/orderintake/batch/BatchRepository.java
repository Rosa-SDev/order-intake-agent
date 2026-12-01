package io.github.rosasdev.orderintake.batch;

import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.Repository;

/**
 * Extends {@link Repository} rather than {@code JpaRepository} for the same reason as
 * {@code ProductRepository}: unsold units of a batch are written off, never deleted, so no
 * delete method is exposed.
 */
public interface BatchRepository extends Repository<Batch, Long> {

	Batch save(Batch batch);

	/**
	 * Fetches the product along with the batch. {@code open-in-view} is disabled on
	 * purpose, so a lazy association would fail once the transaction ends and the web layer
	 * starts reading it; the entity graph states what each query actually needs instead of
	 * making every batch load its product.
	 */
	@EntityGraph(attributePaths = "product")
	Optional<Batch> findById(Long id);

	@EntityGraph(attributePaths = "product")
	List<Batch> findAll();

	@EntityGraph(attributePaths = "product")
	List<Batch> findByProductId(Long productId);

	/**
	 * Loads a batch for the purpose of holding stock against it, forcing its version to be
	 * incremented when the transaction commits.
	 *
	 * <p>Inserting a reservation does not touch the batch row, so plain optimistic locking
	 * would never notice two overlapping holds: both would read the same availability,
	 * both would pass the no-overselling check and both would commit.
	 * {@code OPTIMISTIC_FORCE_INCREMENT} makes them contend for the version column
	 * instead, so the second one fails rather than overselling the batch.
	 *
	 * <p>Only operations that reduce availability need this. Confirming keeps the units
	 * held, delivering moves them from held to delivered, and rejecting or releasing gives
	 * them back; none of those can oversell, so they load the batch normally.
	 */
	@Lock(LockModeType.OPTIMISTIC_FORCE_INCREMENT)
	Optional<Batch> findForStockHoldById(Long id);

}
