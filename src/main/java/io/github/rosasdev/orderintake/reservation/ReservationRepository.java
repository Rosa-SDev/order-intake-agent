package io.github.rosasdev.orderintake.reservation;

import java.util.List;
import java.util.Optional;

import org.springframework.data.repository.Repository;

/**
 * Extends {@link Repository} rather than {@code JpaRepository}: a reservation is rejected
 * or released, never deleted, so no delete method is exposed.
 *
 * <p>{@code findByStatus} answers which drafts are waiting for the owner, which is the
 * queue ADR-0002 depends on. Queries by batch and by customer arrive in step 1.3b,
 * alongside the availability and debt code that needs them.
 */
public interface ReservationRepository extends Repository<Reservation, Long> {

	Reservation save(Reservation reservation);

	Optional<Reservation> findById(Long id);

	List<Reservation> findAll();

	List<Reservation> findByStatus(ReservationStatus status);

}
