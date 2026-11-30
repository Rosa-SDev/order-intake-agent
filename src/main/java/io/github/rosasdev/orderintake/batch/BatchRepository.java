package io.github.rosasdev.orderintake.batch;

import java.util.List;
import java.util.Optional;

import org.springframework.data.repository.Repository;

/**
 * Extends {@link Repository} rather than {@code JpaRepository} for the same reason as
 * {@code ProductRepository}: unsold units of a batch are written off, never deleted, so no
 * delete method is exposed.
 */
public interface BatchRepository extends Repository<Batch, Long> {

	Batch save(Batch batch);

	Optional<Batch> findById(Long id);

	List<Batch> findAll();

}
