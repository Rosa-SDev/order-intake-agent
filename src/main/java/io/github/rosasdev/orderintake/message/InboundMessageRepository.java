package io.github.rosasdev.orderintake.message;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/** Offers no delete, like the other repositories: a message is resolved, never erased. */
public interface InboundMessageRepository extends Repository<InboundMessage, Long> {

	InboundMessage save(InboundMessage message);

	@EntityGraph(attributePaths = { "customer", "reservation" })
	Optional<InboundMessage> findById(Long id);

	@EntityGraph(attributePaths = { "customer", "reservation" })
	Optional<InboundMessage> findByExternalId(String externalId);

	@EntityGraph(attributePaths = { "customer", "reservation" })
	List<InboundMessage> findAllByOrderById();

	@EntityGraph(attributePaths = { "customer", "reservation" })
	List<InboundMessage> findByResolvedAtIsNullOrderById();

	@EntityGraph(attributePaths = { "customer", "reservation" })
	List<InboundMessage> findByReservationIdIn(List<Long> reservationIds);

	List<InboundMessage> findByStatusAndResolvedAtIsNullAndLastAttemptAtBeforeOrderByReceivedAtAscIdAsc(
			MessageStatus status, Instant startedBefore);

	/**
	 * Takes a message for one more attempt, in a single conditional update: it succeeds only
	 * for the version the caller read, so of two threads that read the same version, exactly
	 * one gets 1 and the other 0. A message the owner resolved is hers, and is never taken.
	 */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
			update InboundMessage m
			   set m.handlingAttempts = m.handlingAttempts + 1, m.lastAttemptAt = :now, m.version = m.version + 1
			 where m.id = :id and m.version = :version and m.status = :status and m.resolvedAt is null
			   and m.handlingAttempts < :maxAttempts
			""")
	int startAttempt(Long id, long version, MessageStatus status, int maxAttempts, Instant now);

}
