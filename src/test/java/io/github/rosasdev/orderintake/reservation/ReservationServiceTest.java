package io.github.rosasdev.orderintake.reservation;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;

import io.github.rosasdev.orderintake.TestcontainersConfiguration;
import io.github.rosasdev.orderintake.batch.Batch;
import io.github.rosasdev.orderintake.batch.BatchRepository;
import io.github.rosasdev.orderintake.batch.BatchService;
import io.github.rosasdev.orderintake.customer.Customer;
import io.github.rosasdev.orderintake.customer.CustomerRepository;
import io.github.rosasdev.orderintake.product.Product;
import io.github.rosasdev.orderintake.product.ProductRepository;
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
 * The rules that need the database to answer: business rule 3 (freshness and a live
 * product) and business rule 2 (no overselling).
 *
 * <p>Dates are derived from the injected clock rather than hardcoded, so the fixtures stay
 * correct whenever the suite runs. The zone the clock reads them in is covered separately
 * by {@code ClockConfigurationTest}.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class ReservationServiceTest {

	private static final BigDecimal SEVEN_THOUSAND_PESOS = new BigDecimal("7000");

	@Autowired
	private ReservationService reservationService;

	@Autowired
	private BatchService batchService;

	@Autowired
	private ProductRepository products;

	@Autowired
	private BatchRepository batches;

	@Autowired
	private CustomerRepository customers;

	@Autowired
	private Clock clock;

	private LocalDate today;

	private Customer customer;

	@BeforeEach
	void setUp() {
		this.today = LocalDate.now(this.clock);
		this.customer = this.customers.save(new Customer("Customer A", "@customer_a"));
	}

	private Batch aFreshBatchOf(int quantity) {
		Product product = this.products.save(new Product("Vanilla with chocolate chips", SEVEN_THOUSAND_PESOS));
		return this.batches.save(new Batch(product, this.today.minusDays(1), this.today.plusDays(2), quantity));
	}

	@Nested
	@DisplayName("creating a draft")
	class CreatingADraft {

		@Test
		void holdsUnitsOfTheBatchAsADraftAwaitingApproval() {
			Batch batch = aFreshBatchOf(20);

			Reservation draft = reservationService.createDraft(batch.getId(), customer.getId(), 3);

			assertThat(draft.getId()).isNotNull();
			assertThat(draft.getStatus()).isEqualTo(ReservationStatus.DRAFT);
			assertThat(draft.getPaymentStatus()).isEqualTo(PaymentStatus.PENDING);
			assertThat(draft.getUnitPriceAtReservation()).isEqualByComparingTo(SEVEN_THOUSAND_PESOS);
			assertThat(batchService.availability(batch.getId())).isEqualTo(17);
		}

		@Test
		void isAllowedOnTheLastSellableDayBecauseThatDateIsInclusive() {
			Product product = products.save(new Product("Chocolate", SEVEN_THOUSAND_PESOS));
			Batch batch = batches.save(new Batch(product, today.minusDays(2), today, 20));

			Reservation draft = reservationService.createDraft(batch.getId(), customer.getId(), 1);

			assertThat(draft.getStatus()).isEqualTo(ReservationStatus.DRAFT);
		}

		@Test
		void isRejectedOnceTheBatchIsNoLongerSellable() {
			Product product = products.save(new Product("Chocolate", SEVEN_THOUSAND_PESOS));
			Batch batch = batches.save(new Batch(product, today.minusDays(3), today.minusDays(1), 20));

			assertThatExceptionOfType(DomainRuleViolationException.class)
					.isThrownBy(() -> reservationService.createDraft(batch.getId(), customer.getId(), 1))
					.withMessageContaining("sellable until");
		}

		@Test
		void isRejectedForADiscontinuedFlavor() {
			Product product = products.save(new Product("Red Velvet", new BigDecimal("6000")));
			Batch batch = batches.save(new Batch(product, today.minusDays(1), today.plusDays(2), 20));
			product.deactivate();

			assertThatExceptionOfType(DomainRuleViolationException.class)
					.isThrownBy(() -> reservationService.createDraft(batch.getId(), customer.getId(), 1))
					.withMessageContaining("discontinued");
		}

		@Test
		void isRejectedWhenItWouldExceedWhatIsAvailable() {
			Batch batch = aFreshBatchOf(5);
			reservationService.createDraft(batch.getId(), customer.getId(), 4);

			assertThatExceptionOfType(DomainRuleViolationException.class)
					.isThrownBy(() -> reservationService.createDraft(batch.getId(), customer.getId(), 2))
					.withMessageContaining("only 1");
		}

		@Test
		void isAllowedForExactlyWhatIsLeft() {
			Batch batch = aFreshBatchOf(5);
			reservationService.createDraft(batch.getId(), customer.getId(), 4);

			reservationService.createDraft(batch.getId(), customer.getId(), 1);

			assertThat(batchService.availability(batch.getId())).isZero();
		}

		@Test
		void isRejectedForAnUnknownBatchOrCustomer() {
			Batch batch = aFreshBatchOf(5);

			assertThatExceptionOfType(ResourceNotFoundException.class)
					.isThrownBy(() -> reservationService.createDraft(-1L, customer.getId(), 1))
					.withMessageContaining("batch");
			assertThatExceptionOfType(ResourceNotFoundException.class)
					.isThrownBy(() -> reservationService.createDraft(batch.getId(), -1L, 1))
					.withMessageContaining("customer");
		}

		@Test
		void isRejectedForAQuantityThatIsNotGreaterThanZero() {
			Batch batch = aFreshBatchOf(5);

			assertThatExceptionOfType(IllegalArgumentException.class)
					.isThrownBy(() -> reservationService.createDraft(batch.getId(), customer.getId(), 0));
		}

	}

	@Nested
	@DisplayName("availability")
	class Availability {

		@Test
		void countsDraftsAndConfirmationsAsHeld() {
			Batch batch = aFreshBatchOf(20);
			Reservation first = reservationService.createDraft(batch.getId(), customer.getId(), 3);
			reservationService.createDraft(batch.getId(), customer.getId(), 2);

			reservationService.confirm(first.getId());

			assertThat(batchService.availability(batch.getId())).isEqualTo(15);
		}

		@Test
		void isUnchangedWhenAConfirmedReservationIsDelivered() {
			Batch batch = aFreshBatchOf(20);
			Reservation reservation = reservationService.createDraft(batch.getId(), customer.getId(), 4);
			reservationService.arrangeFulfillment(reservation.getId(), Fulfillment.PICKUP, "Cafeteria", "around noon");
			reservationService.confirm(reservation.getId());

			reservationService.deliver(reservation.getId());

			assertThat(batchService.availability(batch.getId())).isEqualTo(16);
		}

		@Test
		void returnsTheUnitsOfARejectedDraft() {
			Batch batch = aFreshBatchOf(20);
			Reservation reservation = reservationService.createDraft(batch.getId(), customer.getId(), 4);

			reservationService.reject(reservation.getId());

			assertThat(batchService.availability(batch.getId())).isEqualTo(20);
		}

		@Test
		void returnsTheUnitsOfAReleasedReservation() {
			Batch batch = aFreshBatchOf(20);
			Reservation reservation = reservationService.createDraft(batch.getId(), customer.getId(), 4);
			reservationService.confirm(reservation.getId());

			reservationService.release(reservation.getId());

			assertThat(batchService.availability(batch.getId())).isEqualTo(20);
		}

		@Test
		void freesUnitsForANewReservationOnceADraftIsRejected() {
			Batch batch = aFreshBatchOf(2);
			Reservation reservation = reservationService.createDraft(batch.getId(), customer.getId(), 2);
			reservationService.reject(reservation.getId());

			Reservation second = reservationService.createDraft(batch.getId(), customer.getId(), 2);

			assertThat(second.getStatus()).isEqualTo(ReservationStatus.DRAFT);
			assertThat(batchService.availability(batch.getId())).isZero();
		}

	}

	@Nested
	@DisplayName("queries and transitions")
	class QueriesAndTransitions {

		@Test
		void listOnlyTheDraftsWaitingForTheOwner() {
			Batch batch = aFreshBatchOf(20);
			reservationService.createDraft(batch.getId(), customer.getId(), 1);
			Reservation confirmed = reservationService.createDraft(batch.getId(), customer.getId(), 2);
			reservationService.confirm(confirmed.getId());

			assertThat(reservationService.findByStatus(ReservationStatus.DRAFT)).hasSize(1);
			assertThat(reservationService.findByStatus(ReservationStatus.CONFIRMED)).hasSize(1);
		}

		@Test
		void persistAPaymentAgreedWithTheCustomer() {
			Batch batch = aFreshBatchOf(20);
			Reservation reservation = reservationService.createDraft(batch.getId(), customer.getId(), 1);

			reservationService.updatePayment(reservation.getId(), PaymentMethod.TRANSFER, PaymentStatus.CREDIT);

			Reservation found = reservationService.find(reservation.getId());
			assertThat(found.getPaymentMethod()).isEqualTo(PaymentMethod.TRANSFER);
			assertThat(found.getPaymentStatus()).isEqualTo(PaymentStatus.CREDIT);
		}

		@Test
		void areRejectedForAnUnknownReservation() {
			assertThatExceptionOfType(ResourceNotFoundException.class)
					.isThrownBy(() -> reservationService.confirm(-1L))
					.withMessageContaining("reservation");
		}

		@Test
		void stillRefuseAnIllegalTransition() {
			Batch batch = aFreshBatchOf(20);
			Reservation reservation = reservationService.createDraft(batch.getId(), customer.getId(), 1);
			reservationService.reject(reservation.getId());

			assertThatExceptionOfType(DomainRuleViolationException.class)
					.isThrownBy(() -> reservationService.confirm(reservation.getId()));
		}

	}

}
