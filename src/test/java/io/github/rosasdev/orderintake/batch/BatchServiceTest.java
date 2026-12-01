package io.github.rosasdev.orderintake.batch;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;

import io.github.rosasdev.orderintake.TestcontainersConfiguration;
import io.github.rosasdev.orderintake.customer.Customer;
import io.github.rosasdev.orderintake.customer.CustomerRepository;
import io.github.rosasdev.orderintake.product.Product;
import io.github.rosasdev.orderintake.product.ProductRepository;
import io.github.rosasdev.orderintake.reservation.Fulfillment;
import io.github.rosasdev.orderintake.reservation.Reservation;
import io.github.rosasdev.orderintake.reservation.ReservationRepository;
import io.github.rosasdev.orderintake.shared.DomainRuleViolationException;
import io.github.rosasdev.orderintake.shared.ResourceNotFoundException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Write-offs and availability, wired to the reservations that hold the stock.
 *
 * <p>{@code BatchTest} already covers the arithmetic with hand-supplied numbers; what is
 * tested here is that the numbers the service feeds it come from the reservation rows.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class BatchServiceTest {

	private static final BigDecimal SEVEN_THOUSAND_PESOS = new BigDecimal("7000");

	@Autowired
	private BatchService batchService;

	@Autowired
	private ProductRepository products;

	@Autowired
	private BatchRepository batches;

	@Autowired
	private CustomerRepository customers;

	@Autowired
	private ReservationRepository reservations;

	@Autowired
	private Clock clock;

	private LocalDate today;

	private Customer customer;

	private Product product;

	@BeforeEach
	void setUp() {
		this.today = LocalDate.now(this.clock);
		this.customer = this.customers.save(new Customer("Customer A", "@customer_a"));
		this.product = this.products.save(new Product("Vanilla with chocolate chips", SEVEN_THOUSAND_PESOS));
	}

	private Batch aFreshBatchOf(int quantity) {
		return this.batches.save(new Batch(this.product, this.today.minusDays(1), this.today.plusDays(2), quantity));
	}

	private Batch anExpiredBatchOf(int quantity) {
		return this.batches.save(new Batch(this.product, this.today.minusDays(4), this.today.minusDays(1), quantity));
	}

	/**
	 * Reservations are built straight from the entity rather than through
	 * {@code ReservationService}, because the service correctly refuses to reserve an
	 * expired batch. What is being set up here is the situation after the fact: units
	 * reserved while the batch was still fresh, on a batch that has since expired.
	 */
	private Reservation aHeldReservationOf(Batch batch, int quantity) {
		Reservation reservation = this.reservations
				.save(new Reservation(batch, this.customer, quantity, this.clock.instant()));
		reservation.confirm();
		return reservation;
	}

	private Reservation aDeliveredReservationOf(Batch batch, int quantity) {
		Reservation reservation = aHeldReservationOf(batch, quantity);
		reservation.arrangeFulfillment(Fulfillment.PICKUP, "Cafeteria", "around noon");
		reservation.deliver();
		return reservation;
	}

	@Nested
	@DisplayName("registering a batch")
	class Registering {

		@Test
		void startsWithEveryUnitAvailable() {
			Batch batch = batchService.register(product.getId(), today.minusDays(1), today.plusDays(2), 20);

			assertThat(batch.getId()).isNotNull();
			assertThat(batchService.availability(batch.getId())).isEqualTo(20);
			assertThat(batch.getVersion()).isZero();
		}

		@Test
		void isRejectedForAnUnknownProduct() {
			assertThatExceptionOfType(ResourceNotFoundException.class)
					.isThrownBy(() -> batchService.register(-1L, today, today.plusDays(2), 20))
					.withMessageContaining("product");
		}

		@Test
		void isRejectedWhenTheDatesOrTheQuantityMakeNoSense() {
			assertThatExceptionOfType(IllegalArgumentException.class)
					.isThrownBy(() -> batchService.register(product.getId(), today, today.minusDays(1), 20));
			assertThatExceptionOfType(IllegalArgumentException.class)
					.isThrownBy(() -> batchService.register(product.getId(), today, today.plusDays(2), 0));
		}

	}

	@Nested
	@DisplayName("write-offs")
	class WriteOffs {

		@Test
		void recordTheUnsoldUnitsOfAnExpiredBatch() {
			Batch batch = anExpiredBatchOf(20);

			batchService.writeOff(batch.getId(), 5);

			assertThat(batchService.find(batch.getId()).getWrittenOff()).isEqualTo(5);
			assertThat(batchService.availability(batch.getId())).isEqualTo(15);
		}

		@Test
		void areRejectedWhileTheBatchIsStillSellable() {
			Batch batch = aFreshBatchOf(20);

			assertThatExceptionOfType(DomainRuleViolationException.class)
					.isThrownBy(() -> batchService.writeOff(batch.getId(), 5))
					.withMessageContaining("sellable until");
		}

		@Test
		void cannotConsumeUnitsAHeldReservationStillPromises() {
			Batch batch = anExpiredBatchOf(20);
			aHeldReservationOf(batch, 4);

			assertThatExceptionOfType(DomainRuleViolationException.class)
					.isThrownBy(() -> batchService.writeOff(batch.getId(), 20))
					.withMessageContaining("release or deliver");

			assertThat(batchService.availability(batch.getId())).isEqualTo(16);
		}

		@Test
		void canConsumeExactlyTheFreeUnitsLeftByReservations() {
			Batch batch = anExpiredBatchOf(20);
			aDeliveredReservationOf(batch, 10);
			aHeldReservationOf(batch, 4);

			batchService.writeOff(batch.getId(), 6);

			assertThat(batchService.availability(batch.getId())).isZero();
			assertThat(batchService.find(batch.getId()).getWrittenOff()).isEqualTo(6);
		}

		@Test
		void accumulateAcrossSeveralRecordings() {
			Batch batch = anExpiredBatchOf(20);

			batchService.writeOff(batch.getId(), 8);
			batchService.writeOff(batch.getId(), 12);

			assertThat(batchService.find(batch.getId()).getWrittenOff()).isEqualTo(20);
			assertThatExceptionOfType(DomainRuleViolationException.class)
					.isThrownBy(() -> batchService.writeOff(batch.getId(), 1));
		}

		@Test
		void areRejectedForAnUnknownBatch() {
			assertThatExceptionOfType(ResourceNotFoundException.class)
					.isThrownBy(() -> batchService.writeOff(-1L, 1))
					.withMessageContaining("batch");
		}

	}

	@Nested
	@DisplayName("availability")
	class AvailabilityReport {

		@Test
		void subtractsHeldDeliveredAndWrittenOffUnitsTogether() {
			Batch batch = anExpiredBatchOf(20);
			aDeliveredReservationOf(batch, 5);
			aHeldReservationOf(batch, 3);
			batchService.writeOff(batch.getId(), 2);

			assertThat(batchService.availability(batch.getId())).isEqualTo(10);
		}

		@Test
		void isRejectedForAnUnknownBatch() {
			assertThatExceptionOfType(ResourceNotFoundException.class).isThrownBy(() -> batchService.availability(-1L));
		}

	}

}
