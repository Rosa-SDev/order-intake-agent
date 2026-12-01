package io.github.rosasdev.orderintake.batch;

import java.net.URI;
import java.time.LocalDate;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The stock endpoints: register a baked batch, ask what is left, record what was not sold.
 */
@RestController
@RequestMapping("/api/batches")
class BatchController {

	private final BatchService batches;

	BatchController(BatchService batches) {
		this.batches = batches;
	}

	@PostMapping
	ResponseEntity<BatchResponse> register(@Valid @RequestBody RegisterBatchRequest request) {
		Batch batch = this.batches.register(request.productId(), request.bakedOn(), request.sellableUntil(),
				request.quantity());
		return ResponseEntity.created(URI.create("/api/batches/" + batch.getId())).body(BatchResponse.of(batch));
	}

	@GetMapping
	List<BatchResponse> list() {
		return this.batches.findAll().stream().map(BatchResponse::of).toList();
	}

	@GetMapping("/{id}")
	BatchResponse find(@PathVariable Long id) {
		return BatchResponse.of(this.batches.find(id));
	}

	/** Units nobody has been promised yet, computed from the reservations. */
	@GetMapping("/{id}/availability")
	AvailabilityResponse availability(@PathVariable Long id) {
		return new AvailabilityResponse(id, this.batches.availability(id));
	}

	/**
	 * Records unsold units of an expired batch as a loss. Returns 409 while the batch is
	 * still sellable, or when units a reservation still holds would be consumed.
	 */
	@PostMapping("/{id}/write-offs")
	BatchResponse writeOff(@PathVariable Long id, @Valid @RequestBody WriteOffRequest request) {
		return BatchResponse.of(this.batches.writeOff(id, request.units()));
	}

	/**
	 * The counts are boxed on purpose. Jackson fails outright when a missing JSON property
	 * has to become a primitive, which would answer with an opaque "body could not be read"
	 * instead of naming the field; an {@code Integer} lets Bean Validation report it
	 * properly.
	 */
	record RegisterBatchRequest(@NotNull Long productId, @NotNull LocalDate bakedOn,
			@NotNull LocalDate sellableUntil, @NotNull @Positive Integer quantity) {
	}

	record WriteOffRequest(@NotNull @Positive Integer units) {
	}

	record BatchResponse(Long id, Long productId, String productName, LocalDate bakedOn, LocalDate sellableUntil,
			int quantity, int writtenOff) {

		static BatchResponse of(Batch batch) {
			return new BatchResponse(batch.getId(), batch.getProduct().getId(), batch.getProduct().getName(),
					batch.getBakedOn(), batch.getSellableUntil(), batch.getQuantity(), batch.getWrittenOff());
		}

	}

	record AvailabilityResponse(Long batchId, int available) {
	}

}
