package io.github.rosasdev.orderintake.reservation;

import java.util.List;

import org.springframework.data.repository.Repository;

/** Like the other repositories, offers no delete: an audit trail is only added to. */
public interface ReservationEventRepository extends Repository<ReservationEvent, Long> {

	ReservationEvent save(ReservationEvent event);

	List<ReservationEvent> findByReservationIdOrderById(Long reservationId);

}
