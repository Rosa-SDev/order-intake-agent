package io.github.rosasdev.orderintake.reservation;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The reservation endpoints.
 *
 * <p>Creation always produces a {@code DRAFT}: there is no endpoint that creates a
 * confirmed reservation, so ADR-0002 holds at the edge of the system and not only inside
 * it. The transitions are separate POSTs rather than a {@code PATCH} that sets a status,
 * because each one is a decision with its own rules, and a status field would invite
 * clients to set any value they liked.
 */
@RestController
@RequestMapping("/api/reservations")
class ReservationController {

	private final ReservationService reservations;

	ReservationController(ReservationService reservations) {
		this.reservations = reservations;
	}

	/**
	 * Holds units for a customer as a draft. Returns 409 when the flavor is discontinued,
	 * the batch is no longer sellable, or the batch does not have that many units left.
	 *
	 * <p>Place, time and fulfillment are optional, because most messages arrive without
	 * them.
	 */
	@PostMapping
	ResponseEntity<ReservationResponse> create(@Valid @RequestBody CreateReservationRequest request) {
		Reservation reservation = this.reservations.createDraft(request.batchId(), request.customerId(),
				request.quantity());
		if (request.fulfillment() != null) {
			reservation = this.reservations.arrangeFulfillment(reservation.getId(), request.fulfillment(),
					request.location(), request.timeWindow());
		}
		return ResponseEntity.created(URI.create("/api/reservations/" + reservation.getId()))
				.body(ReservationResponse.of(reservation));
	}

	/** Lists every reservation, or only those in one state, such as the drafts to approve. */
	@GetMapping
	List<ReservationResponse> list(@RequestParam(required = false) ReservationStatus status) {
		List<Reservation> found = (status == null) ? this.reservations.findAll()
				: this.reservations.findByStatus(status);
		return found.stream().map(ReservationResponse::of).toList();
	}

	@GetMapping("/{id}")
	ReservationResponse find(@PathVariable Long id) {
		return ReservationResponse.of(this.reservations.find(id));
	}

	/** Who did what to this reservation, oldest first. */
	@GetMapping("/{id}/events")
	List<EventResponse> events(@PathVariable Long id) {
		return this.reservations.history(id).stream().map(EventResponse::of).toList();
	}

	/** The owner approves the draft. 409 from any other state. */
	@PostMapping("/{id}/confirm")
	ReservationResponse confirm(@PathVariable Long id) {
		return ReservationResponse.of(this.reservations.confirm(id));
	}

	/** The owner rejects the draft. 409 if the money was already received. */
	@PostMapping("/{id}/reject")
	ReservationResponse reject(@PathVariable Long id) {
		return ReservationResponse.of(this.reservations.reject(id));
	}

	/** The cookies change hands. 409 while the fulfillment is still unarranged. */
	@PostMapping("/{id}/deliver")
	ReservationResponse deliver(@PathVariable Long id) {
		return ReservationResponse.of(this.reservations.deliver(id));
	}

	/** The customer cancels. 409 if the money was already received. */
	@PostMapping("/{id}/release")
	ReservationResponse release(@PathVariable Long id) {
		return ReservationResponse.of(this.reservations.release(id));
	}

	/**
	 * Records where and when the handover happens.
	 *
	 * <p>Delivering requires the fulfillment to be arranged, so without this endpoint a
	 * reservation created without it could never be delivered through the API.
	 */
	@PatchMapping("/{id}/fulfillment")
	ReservationResponse arrangeFulfillment(@PathVariable Long id,
			@Valid @RequestBody ArrangeFulfillmentRequest request) {
		return ReservationResponse.of(this.reservations.arrangeFulfillment(id, request.fulfillment(),
				request.location(), request.timeWindow()));
	}

	/**
	 * Records how the customer pays and where the money is. Returns 409 for a rejected or
	 * released reservation, where no sale took place.
	 */
	@PatchMapping("/{id}/payment")
	ReservationResponse updatePayment(@PathVariable Long id, @Valid @RequestBody UpdatePaymentRequest request) {
		return ReservationResponse.of(this.reservations.updatePayment(id, request.method(), request.status()));
	}

	/**
	 * {@code quantity} is boxed on purpose. Jackson fails outright when a missing JSON
	 * property has to become a primitive, which would answer with an opaque "body could not
	 * be read" instead of naming the field; an {@code Integer} lets Bean Validation report
	 * it properly. In a request body, absent and zero are different things.
	 */
	record CreateReservationRequest(@NotNull Long batchId, @NotNull Long customerId,
			@NotNull @Positive Integer quantity, Fulfillment fulfillment, @Size(max = 120) String location,
			@Size(max = 120) String timeWindow) {
	}

	record ArrangeFulfillmentRequest(@NotNull Fulfillment fulfillment, @Size(max = 120) String location,
			@Size(max = 120) String timeWindow) {
	}

	/** The method stays optional: a customer can promise to pay without saying how. */
	record UpdatePaymentRequest(PaymentMethod method, @NotNull PaymentStatus status) {
	}

	record ReservationResponse(Long id, Long batchId, Long customerId, String customerAlias, int quantity,
			BigDecimal unitPrice, BigDecimal total, ReservationStatus status, Fulfillment fulfillment,
			String location, String timeWindow, PaymentMethod paymentMethod, PaymentStatus paymentStatus,
			Instant createdAt) {

		static ReservationResponse of(Reservation reservation) {
			return new ReservationResponse(reservation.getId(), reservation.getBatch().getId(),
					reservation.getCustomer().getId(), reservation.getCustomer().getAlias(),
					reservation.getQuantity(), reservation.getUnitPriceAtReservation(), reservation.total(),
					reservation.getStatus(), reservation.getFulfillment(), reservation.getLocation(),
					reservation.getTimeWindow(), reservation.getPaymentMethod(), reservation.getPaymentStatus(),
					reservation.getCreatedAt());
		}

	}

	record EventResponse(ReservationEvent.Type type, Actor actor, ReservationStatus status,
			PaymentStatus paymentStatus, Instant occurredAt) {

		static EventResponse of(ReservationEvent event) {
			return new EventResponse(event.getType(), event.getActor(), event.getStatus(), event.getPaymentStatus(),
					event.getOccurredAt());
		}

	}

}
