package io.github.rosasdev.orderintake.reservation;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Extends {@link Repository} rather than {@code JpaRepository}: a reservation is rejected
 * or released, never deleted, so no delete method is exposed.
 *
 * <p>{@code findByStatus} answers which drafts are waiting for the owner, which is the
 * queue ADR-0002 depends on.
 */
public interface ReservationRepository extends Repository<Reservation, Long> {

	Reservation save(Reservation reservation);

	/**
	 * Fetches the batch and the customer along with the reservation. {@code open-in-view}
	 * is disabled, so a lazy association would fail once the transaction ends and the web
	 * layer starts reading it.
	 */
	@EntityGraph(attributePaths = { "batch", "customer" })
	Optional<Reservation> findById(Long id);

	@EntityGraph(attributePaths = { "batch", "customer" })
	List<Reservation> findAll();

	@EntityGraph(attributePaths = { "batch", "customer" })
	List<Reservation> findByStatus(ReservationStatus status);

	List<Reservation> findByBatchId(Long batchId);

	List<Reservation> findByCustomerId(Long customerId);

	/**
	 * Sums the units of one batch promised in the given states. Aggregating in the database
	 * rather than loading every row keeps the no-overselling check to a single query, and
	 * returns zero rather than null for a batch nobody has reserved yet.
	 */
	@Query("SELECT COALESCE(SUM(r.quantity), 0) FROM Reservation r"
			+ " WHERE r.batch.id = :batchId AND r.status IN :statuses")
	int sumQuantityByBatch(@Param("batchId") Long batchId,
			@Param("statuses") Collection<ReservationStatus> statuses);

	/**
	 * Business rule 5: what a customer owes is the value of what they were handed and
	 * agreed to pay for later. The frozen price is used, so a later price change never
	 * moves a debt that already exists.
	 */
	@Query("SELECT COALESCE(SUM(r.unitPriceAtReservation * r.quantity), 0) FROM Reservation r"
			+ " WHERE r.customer.id = :customerId AND r.status = :status"
			+ " AND r.paymentStatus = :paymentStatus")
	BigDecimal sumOutstanding(@Param("customerId") Long customerId, @Param("status") ReservationStatus status,
			@Param("paymentStatus") PaymentStatus paymentStatus);

}
