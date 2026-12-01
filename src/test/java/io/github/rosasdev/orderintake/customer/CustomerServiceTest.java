package io.github.rosasdev.orderintake.customer;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;

import io.github.rosasdev.orderintake.TestcontainersConfiguration;
import io.github.rosasdev.orderintake.batch.Batch;
import io.github.rosasdev.orderintake.batch.BatchRepository;
import io.github.rosasdev.orderintake.product.Product;
import io.github.rosasdev.orderintake.product.ProductRepository;
import io.github.rosasdev.orderintake.reservation.Fulfillment;
import io.github.rosasdev.orderintake.reservation.PaymentMethod;
import io.github.rosasdev.orderintake.reservation.PaymentStatus;
import io.github.rosasdev.orderintake.reservation.Reservation;
import io.github.rosasdev.orderintake.reservation.ReservationService;
import io.github.rosasdev.orderintake.shared.ResourceNotFoundException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Business rule 5: a customer's debt is the value of what they were handed over and agreed
 * to pay for later.
 *
 * <p>This was the first pain point in the discovery, so the tests pin down what does
 * <em>not</em> count as much as what does.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class CustomerServiceTest {

	private static final BigDecimal SEVEN_THOUSAND_PESOS = new BigDecimal("7000");

	@Autowired
	private CustomerService customerService;

	@Autowired
	private ReservationService reservationService;

	@Autowired
	private ProductRepository products;

	@Autowired
	private BatchRepository batches;

	@Autowired
	private Clock clock;

	private LocalDate today;

	private Product product;

	private Batch batch;

	@BeforeEach
	void setUp() {
		this.today = LocalDate.now(this.clock);
		this.product = this.products.save(new Product("Vanilla with chocolate chips", SEVEN_THOUSAND_PESOS));
		this.batch = this.batches.save(new Batch(this.product, this.today.minusDays(1), this.today.plusDays(2), 20));
	}

	/** Takes a reservation all the way to delivered, which debt depends on. */
	private Reservation aDeliveredReservation(Long customerId, int quantity) {
		Reservation reservation = this.reservationService.createDraft(this.batch.getId(), customerId, quantity);
		this.reservationService.arrangeFulfillment(reservation.getId(), Fulfillment.PICKUP, "Cafeteria", "noon");
		this.reservationService.confirm(reservation.getId());
		this.reservationService.deliver(reservation.getId());
		return reservation;
	}

	@Nested
	@DisplayName("a customer")
	class Registering {

		@Test
		void startsWithNoDebt() {
			Customer customer = customerService.register("Customer A", "@customer_a");

			assertThat(customerService.debtOf(customer.getId())).isEqualByComparingTo(BigDecimal.ZERO);
		}

		@Test
		void canBeRegisteredWithoutAContact() {
			Customer customer = customerService.register("Customer B", null);

			assertThat(customerService.find(customer.getId()).getContact()).isNull();
		}

		@Test
		void isRejectedWithoutAnAlias() {
			assertThatExceptionOfType(IllegalArgumentException.class)
					.isThrownBy(() -> customerService.register("  ", "@nobody"));
		}

		@Test
		void hasNoDebtIfTheyDoNotExist() {
			assertThatExceptionOfType(ResourceNotFoundException.class).isThrownBy(() -> customerService.debtOf(-1L))
					.withMessageContaining("customer");
		}

	}

	@Nested
	@DisplayName("debt")
	class Debt {

		@Test
		void countsWhatWasHandedOverOnCredit() {
			Customer customer = customerService.register("Customer A", "@customer_a");
			Reservation reservation = aDeliveredReservation(customer.getId(), 2);
			reservationService.updatePayment(reservation.getId(), PaymentMethod.CASH, PaymentStatus.CREDIT);

			assertThat(customerService.debtOf(customer.getId())).isEqualByComparingTo(new BigDecimal("14000"));
		}

		@Test
		void addsUpSeveralCreditSales() {
			Customer customer = customerService.register("Customer A", "@customer_a");
			Reservation first = aDeliveredReservation(customer.getId(), 2);
			Reservation second = aDeliveredReservation(customer.getId(), 1);
			reservationService.updatePayment(first.getId(), PaymentMethod.CASH, PaymentStatus.CREDIT);
			reservationService.updatePayment(second.getId(), PaymentMethod.TRANSFER, PaymentStatus.CREDIT);

			assertThat(customerService.debtOf(customer.getId())).isEqualByComparingTo(new BigDecimal("21000"));
		}

		@Test
		void ignoresWhatWasAlreadyPaid() {
			Customer customer = customerService.register("Customer A", "@customer_a");
			Reservation reservation = aDeliveredReservation(customer.getId(), 2);
			reservationService.updatePayment(reservation.getId(), PaymentMethod.TRANSFER, PaymentStatus.PAID);

			assertThat(customerService.debtOf(customer.getId())).isEqualByComparingTo(BigDecimal.ZERO);
		}

		@Test
		void disappearsWhenTheCustomerPaysDaysLater() {
			Customer customer = customerService.register("Customer A", "@customer_a");
			Reservation reservation = aDeliveredReservation(customer.getId(), 3);
			reservationService.updatePayment(reservation.getId(), PaymentMethod.CASH, PaymentStatus.CREDIT);
			assertThat(customerService.debtOf(customer.getId())).isEqualByComparingTo(new BigDecimal("21000"));

			reservationService.updatePayment(reservation.getId(), PaymentMethod.CASH, PaymentStatus.PAID);

			assertThat(customerService.debtOf(customer.getId())).isEqualByComparingTo(BigDecimal.ZERO);
		}

		/**
		 * A credit agreement before the handover records an intention, not a debt: the
		 * cookie has not changed hands, so there is nothing to owe yet.
		 */
		@Test
		void doesNotCountACreditAgreementOnADraft() {
			Customer customer = customerService.register("Customer A", "@customer_a");
			Reservation draft = reservationService.createDraft(batch.getId(), customer.getId(), 2);
			reservationService.updatePayment(draft.getId(), PaymentMethod.CASH, PaymentStatus.CREDIT);

			assertThat(customerService.debtOf(customer.getId())).isEqualByComparingTo(BigDecimal.ZERO);
		}

		@Test
		void doesNotCountACreditAgreementOnAConfirmedReservation() {
			Customer customer = customerService.register("Customer A", "@customer_a");
			Reservation reservation = reservationService.createDraft(batch.getId(), customer.getId(), 2);
			reservationService.confirm(reservation.getId());
			reservationService.updatePayment(reservation.getId(), PaymentMethod.CASH, PaymentStatus.CREDIT);

			assertThat(customerService.debtOf(customer.getId())).isEqualByComparingTo(BigDecimal.ZERO);
		}

		@ParameterizedTest
		@EnumSource(value = PaymentStatus.class, names = { "PENDING", "PAID" })
		void doesNotCountDeliveriesThatWereNotOnCredit(PaymentStatus paymentStatus) {
			Customer customer = customerService.register("Customer A", "@customer_a");
			Reservation reservation = aDeliveredReservation(customer.getId(), 2);
			reservationService.updatePayment(reservation.getId(), PaymentMethod.CASH, paymentStatus);

			assertThat(customerService.debtOf(customer.getId())).isEqualByComparingTo(BigDecimal.ZERO);
		}

		@Test
		void doesNotCountReservationsThatNeverBecameASale() {
			Customer customer = customerService.register("Customer A", "@customer_a");
			Reservation rejected = reservationService.createDraft(batch.getId(), customer.getId(), 2);
			reservationService.updatePayment(rejected.getId(), PaymentMethod.CASH, PaymentStatus.CREDIT);
			reservationService.reject(rejected.getId());
			Reservation released = reservationService.createDraft(batch.getId(), customer.getId(), 1);
			reservationService.updatePayment(released.getId(), PaymentMethod.CASH, PaymentStatus.CREDIT);
			reservationService.confirm(released.getId());
			reservationService.release(released.getId());

			assertThat(customerService.debtOf(customer.getId())).isEqualByComparingTo(BigDecimal.ZERO);
		}

		@Test
		void keepsEachCustomersDebtSeparate() {
			Customer owing = customerService.register("Customer A", "@customer_a");
			Customer paying = customerService.register("Customer B", "@customer_b");
			Reservation onCredit = aDeliveredReservation(owing.getId(), 2);
			Reservation paid = aDeliveredReservation(paying.getId(), 3);
			reservationService.updatePayment(onCredit.getId(), PaymentMethod.CASH, PaymentStatus.CREDIT);
			reservationService.updatePayment(paid.getId(), PaymentMethod.CASH, PaymentStatus.PAID);

			assertThat(customerService.debtOf(owing.getId())).isEqualByComparingTo(new BigDecimal("14000"));
			assertThat(customerService.debtOf(paying.getId())).isEqualByComparingTo(BigDecimal.ZERO);
		}

		/**
		 * Business rule 4 reaching all the way through: the debt is computed from the price
		 * frozen on the reservation, so raising the catalog price today cannot make last
		 * week's debt larger.
		 */
		@Test
		void usesThePriceFrozenWhenTheReservationWasCreated() {
			Customer customer = customerService.register("Customer A", "@customer_a");
			Reservation reservation = aDeliveredReservation(customer.getId(), 2);
			reservationService.updatePayment(reservation.getId(), PaymentMethod.CASH, PaymentStatus.CREDIT);

			product.changePrice(new BigDecimal("9000"));

			assertThat(customerService.debtOf(customer.getId())).isEqualByComparingTo(new BigDecimal("14000"));
		}

	}

}
