package io.github.rosasdev.orderintake.message;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.EntityGraph;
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

}
