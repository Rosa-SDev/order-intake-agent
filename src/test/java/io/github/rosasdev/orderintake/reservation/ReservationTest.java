package io.github.rosasdev.orderintake.reservation;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import io.github.rosasdev.orderintake.batch.Batch;
import io.github.rosasdev.orderintake.customer.Customer;
import io.github.rosasdev.orderintake.product.Product;
import io.github.rosasdev.orderintake.shared.DomainRuleViolationException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Unit tests for the reservation rules. No Spring context and no database: the creation
 * time is passed in, so every rule is checked against values the test controls.
 *
 * <p>Each rejected operation is asserted twice: that it throws, and that the reservation
 * is left exactly as it was. A guard that throws after half-applying a change would pass
 * the first assertion and fail the second.
 */
class ReservationTest {

	private static final BigDecimal SEVEN_THOUSAND_PESOS = new BigDecimal("7000");

	private static final Instant CREATED_AT = Instant.parse("2026-03-03T14:30:00Z");

	private static Batch aBatch() {
		Product product = new Product("Vanilla with chocolate chips", SEVEN_THOUSAND_PESOS);
		return new Batch(product, LocalDate.of(2026, 3, 2), LocalDate.of(2026, 3, 6), 20);
	}

	private static Customer aCustomer() {
		return new Customer("Customer A", "@customer_a");
	}

	private static Reservation aDraftOf(int quantity) {
		return new Reservation(aBatch(), aCustomer(), quantity, CREATED_AT);
	}

	/**
	 * Builds a reservation that has already reached the given state, so that every
	 * operation can be tried from every state.
	 */
	private static Reservation aReservationIn(ReservationStatus status) {
		Reservation reservation = aDraftOf(2);
		switch (status) {
			case DRAFT -> {
			}
			case CONFIRMED -> reservation.confirm();
			case DELIVERED -> {
				reservation.arrangeFulfillment(Fulfillment.PICKUP, "Cafeteria", "around noon");
				reservation.confirm();
				reservation.deliver();
			}
			case REJECTED -> reservation.reject();
			case RELEASED -> {
				reservation.confirm();
				reservation.release();
			}
		}
		assertThat(reservation.getStatus()).isEqualTo(status);
		return reservation;
	}

	@Nested
	@DisplayName("creation")
	class Creation {

		@Test
		void startsAsADraftThatNobodyHasPaid() {
			Reservation reservation = aDraftOf(2);

			assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.DRAFT);
			assertThat(reservation.getPaymentStatus()).isEqualTo(PaymentStatus.PENDING);
			assertThat(reservation.getPaymentMethod()).isNull();
			assertThat(reservation.getQuantity()).isEqualTo(2);
			assertThat(reservation.getCreatedAt()).isEqualTo(CREATED_AT);
		}

		@Test
		void leavesTheHandoverUnarrangedBecauseMostMessagesDoNotSayWhereOrWhen() {
			Reservation reservation = aDraftOf(2);

			assertThat(reservation.getFulfillment()).isNull();
			assertThat(reservation.getLocation()).isNull();
			assertThat(reservation.getTimeWindow()).isNull();
		}

		@Test
		void copiesTheCurrentPriceOfTheProduct() {
			Reservation reservation = aDraftOf(2);

			assertThat(reservation.getUnitPriceAtReservation()).isEqualByComparingTo(SEVEN_THOUSAND_PESOS);
		}

		@ParameterizedTest
		@ValueSource(ints = { 0, -1 })
		void rejectsAQuantityThatIsNotGreaterThanZero(int quantity) {
			assertThatExceptionOfType(IllegalArgumentException.class).isThrownBy(() -> aDraftOf(quantity))
					.withMessageContaining("greater than zero");
		}

		@Test
		void rejectsAReservationWithoutABatchACustomerOrACreationTime() {
			assertThatExceptionOfType(IllegalArgumentException.class)
					.isThrownBy(() -> new Reservation(null, aCustomer(), 2, CREATED_AT))
					.withMessageContaining("batch");
			assertThatExceptionOfType(IllegalArgumentException.class)
					.isThrownBy(() -> new Reservation(aBatch(), null, 2, CREATED_AT))
					.withMessageContaining("customer");
			assertThatExceptionOfType(IllegalArgumentException.class)
					.isThrownBy(() -> new Reservation(aBatch(), aCustomer(), 2, null))
					.withMessageContaining("createdAt");
		}

	}

	@Nested
	@DisplayName("frozen price")
	class FrozenPrice {

		@Test
		void survivesALaterPriceChangeOnTheProduct() {
			Product product = new Product("Vanilla with chocolate chips", new BigDecimal("6000"));
			Batch batch = new Batch(product, LocalDate.of(2026, 3, 2), LocalDate.of(2026, 3, 6), 20);
			Reservation reservation = new Reservation(batch, aCustomer(), 3, CREATED_AT);

			product.changePrice(SEVEN_THOUSAND_PESOS);

			assertThat(reservation.getUnitPriceAtReservation()).isEqualByComparingTo(new BigDecimal("6000"));
			assertThat(product.getUnitPrice()).isEqualByComparingTo(SEVEN_THOUSAND_PESOS);
		}

		@Test
		void isWhatTheTotalIsComputedFrom() {
			Product product = new Product("Vanilla with chocolate chips", new BigDecimal("6000"));
			Batch batch = new Batch(product, LocalDate.of(2026, 3, 2), LocalDate.of(2026, 3, 6), 20);
			Reservation reservation = new Reservation(batch, aCustomer(), 3, CREATED_AT);

			product.changePrice(SEVEN_THOUSAND_PESOS);

			assertThat(reservation.total()).isEqualByComparingTo(new BigDecimal("18000"));
		}

	}

	@Nested
	@DisplayName("confirm")
	class Confirm {

		@Test
		void movesADraftToConfirmed() {
			Reservation reservation = aReservationIn(ReservationStatus.DRAFT);

			reservation.confirm();

			assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
		}

		@ParameterizedTest
		@EnumSource(value = ReservationStatus.class, names = { "CONFIRMED", "DELIVERED", "REJECTED", "RELEASED" })
		void isRejectedFromEveryOtherState(ReservationStatus from) {
			Reservation reservation = aReservationIn(from);

			assertThatExceptionOfType(DomainRuleViolationException.class).isThrownBy(reservation::confirm)
					.withMessageContaining("cannot become CONFIRMED");
			assertThat(reservation.getStatus()).isEqualTo(from);
		}

	}

	@Nested
	@DisplayName("reject")
	class Reject {

		@Test
		void movesADraftToRejected() {
			Reservation reservation = aReservationIn(ReservationStatus.DRAFT);

			reservation.reject();

			assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.REJECTED);
		}

		@ParameterizedTest
		@EnumSource(value = ReservationStatus.class, names = { "CONFIRMED", "DELIVERED", "REJECTED", "RELEASED" })
		void isRejectedFromEveryOtherState(ReservationStatus from) {
			Reservation reservation = aReservationIn(from);

			assertThatExceptionOfType(DomainRuleViolationException.class).isThrownBy(reservation::reject)
					.withMessageContaining("cannot become REJECTED");
			assertThat(reservation.getStatus()).isEqualTo(from);
		}

		@Test
		void isAllowedWhenTheCustomerOnlyAgreedToPayLater() {
			Reservation reservation = aReservationIn(ReservationStatus.DRAFT);
			reservation.updatePayment(PaymentMethod.CASH, PaymentStatus.CREDIT);

			reservation.reject();

			assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.REJECTED);
		}

		@Test
		void isRejectedWhenTheMoneyWasAlreadyReceived() {
			Reservation reservation = aReservationIn(ReservationStatus.DRAFT);
			reservation.updatePayment(PaymentMethod.TRANSFER, PaymentStatus.PAID);

			assertThatExceptionOfType(DomainRuleViolationException.class).isThrownBy(reservation::reject)
					.withMessageContaining("refund the money");

			assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.DRAFT);
			assertThat(reservation.getPaymentStatus()).isEqualTo(PaymentStatus.PAID);
		}

		@Test
		void succeedsOnceTheRefundIsRecorded() {
			Reservation reservation = aReservationIn(ReservationStatus.DRAFT);
			reservation.updatePayment(PaymentMethod.TRANSFER, PaymentStatus.PAID);

			reservation.updatePayment(PaymentMethod.TRANSFER, PaymentStatus.PENDING);
			reservation.reject();

			assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.REJECTED);
		}

		@Test
		void reportsTheIllegalTransitionRatherThanThePayment() {
			Reservation paidAndDelivered = aReservationIn(ReservationStatus.DELIVERED);
			paidAndDelivered.updatePayment(PaymentMethod.TRANSFER, PaymentStatus.PAID);

			assertThatExceptionOfType(DomainRuleViolationException.class).isThrownBy(paidAndDelivered::reject)
					.withMessageContaining("cannot become REJECTED");
		}

	}

	@Nested
	@DisplayName("deliver")
	class Deliver {

		@Test
		void movesAConfirmedReservationToDeliveredOnceTheHandoverIsArranged() {
			Reservation reservation = aDraftOf(2);
			reservation.arrangeFulfillment(Fulfillment.DELIVERY, "Building 33", "until 11am");
			reservation.confirm();

			reservation.deliver();

			assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.DELIVERED);
		}

		@Test
		void isRejectedWhileTheHandoverIsStillUnarranged() {
			Reservation reservation = aReservationIn(ReservationStatus.CONFIRMED);

			assertThatExceptionOfType(DomainRuleViolationException.class).isThrownBy(reservation::deliver)
					.withMessageContaining("fulfillment is arranged");
			assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
		}

		@ParameterizedTest
		@EnumSource(value = ReservationStatus.class, names = { "DRAFT", "DELIVERED", "REJECTED", "RELEASED" })
		void isRejectedFromEveryOtherState(ReservationStatus from) {
			Reservation reservation = aReservationIn(from);

			assertThatExceptionOfType(DomainRuleViolationException.class).isThrownBy(reservation::deliver)
					.withMessageContaining("cannot become DELIVERED");
			assertThat(reservation.getStatus()).isEqualTo(from);
		}

		@Test
		void reportsTheIllegalTransitionRatherThanTheMissingFulfillment() {
			Reservation draft = aReservationIn(ReservationStatus.DRAFT);

			assertThatExceptionOfType(DomainRuleViolationException.class).isThrownBy(draft::deliver)
					.withMessageContaining("cannot become DELIVERED");
		}

	}

	@Nested
	@DisplayName("release")
	class Release {

		@Test
		void movesAConfirmedReservationToReleased() {
			Reservation reservation = aReservationIn(ReservationStatus.CONFIRMED);

			reservation.release();

			assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.RELEASED);
		}

		@Test
		void isAllowedWhenTheCustomerOnlyAgreedToPayLater() {
			Reservation reservation = aReservationIn(ReservationStatus.CONFIRMED);
			reservation.updatePayment(PaymentMethod.CASH, PaymentStatus.CREDIT);

			reservation.release();

			assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.RELEASED);
		}

		@Test
		void isRejectedWhenTheMoneyWasAlreadyReceived() {
			Reservation reservation = aReservationIn(ReservationStatus.CONFIRMED);
			reservation.updatePayment(PaymentMethod.TRANSFER, PaymentStatus.PAID);

			assertThatExceptionOfType(DomainRuleViolationException.class).isThrownBy(reservation::release)
					.withMessageContaining("refund the money");

			assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
			assertThat(reservation.getPaymentStatus()).isEqualTo(PaymentStatus.PAID);
		}

		@Test
		void succeedsOnceTheRefundIsRecorded() {
			Reservation reservation = aReservationIn(ReservationStatus.CONFIRMED);
			reservation.updatePayment(PaymentMethod.TRANSFER, PaymentStatus.PAID);

			reservation.updatePayment(PaymentMethod.TRANSFER, PaymentStatus.PENDING);
			reservation.release();

			assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.RELEASED);
			assertThat(reservation.getPaymentStatus()).isEqualTo(PaymentStatus.PENDING);
		}

		@ParameterizedTest
		@EnumSource(value = ReservationStatus.class, names = { "DRAFT", "DELIVERED", "REJECTED", "RELEASED" })
		void isRejectedFromEveryOtherState(ReservationStatus from) {
			Reservation reservation = aReservationIn(from);

			assertThatExceptionOfType(DomainRuleViolationException.class).isThrownBy(reservation::release)
					.withMessageContaining("cannot become RELEASED");
			assertThat(reservation.getStatus()).isEqualTo(from);
		}

		@Test
		void reportsTheIllegalTransitionRatherThanThePayment() {
			Reservation paidDraft = aReservationIn(ReservationStatus.DRAFT);
			paidDraft.updatePayment(PaymentMethod.TRANSFER, PaymentStatus.PAID);

			assertThatExceptionOfType(DomainRuleViolationException.class).isThrownBy(paidDraft::release)
					.withMessageContaining("cannot become RELEASED");
		}

	}

	@Nested
	@DisplayName("payment")
	class Payment {

		@ParameterizedTest
		@EnumSource(value = ReservationStatus.class, names = { "DRAFT", "CONFIRMED", "DELIVERED" })
		void canBeRecordedWhileASaleIsHappening(ReservationStatus state) {
			Reservation reservation = aReservationIn(state);

			reservation.updatePayment(PaymentMethod.CASH, PaymentStatus.PAID);

			assertThat(reservation.getPaymentMethod()).isEqualTo(PaymentMethod.CASH);
			assertThat(reservation.getPaymentStatus()).isEqualTo(PaymentStatus.PAID);
		}

		@ParameterizedTest
		@EnumSource(value = ReservationStatus.class, names = { "REJECTED", "RELEASED" })
		void cannotBeRecordedWhereNoSaleTookPlace(ReservationStatus state) {
			Reservation reservation = aReservationIn(state);

			assertThatExceptionOfType(DomainRuleViolationException.class)
					.isThrownBy(() -> reservation.updatePayment(PaymentMethod.CASH, PaymentStatus.PAID))
					.withMessageContaining("no sale took place");

			assertThat(reservation.getPaymentStatus()).isEqualTo(PaymentStatus.PENDING);
			assertThat(reservation.getPaymentMethod()).isNull();
		}

		@ParameterizedTest
		@EnumSource(value = ReservationStatus.class, names = { "DRAFT", "CONFIRMED", "DELIVERED" })
		void acceptsCreditInEveryStateWhereASaleIsHappening(ReservationStatus state) {
			Reservation reservation = aReservationIn(state);

			reservation.updatePayment(PaymentMethod.CASH, PaymentStatus.CREDIT);

			assertThat(reservation.getPaymentStatus()).isEqualTo(PaymentStatus.CREDIT);
		}

		@ParameterizedTest
		@EnumSource(PaymentMethod.class)
		void treatsTheMethodAndTheStatusAsIndependent(PaymentMethod method) {
			Reservation reservation = aReservationIn(ReservationStatus.CONFIRMED);

			reservation.updatePayment(method, PaymentStatus.CREDIT);

			assertThat(reservation.getPaymentMethod()).isEqualTo(method);
			assertThat(reservation.getPaymentStatus()).isEqualTo(PaymentStatus.CREDIT);
		}

		@Test
		void allowsAnUnknownMethodWhileTheCustomerOnlyPromisedToPay() {
			Reservation reservation = aReservationIn(ReservationStatus.CONFIRMED);

			reservation.updatePayment(null, PaymentStatus.CREDIT);

			assertThat(reservation.getPaymentMethod()).isNull();
			assertThat(reservation.getPaymentStatus()).isEqualTo(PaymentStatus.CREDIT);
		}

		@Test
		void canBeCorrectedFromPaidBackToCreditBecauseTheOwnerVerifiesItByHand() {
			Reservation reservation = aReservationIn(ReservationStatus.DELIVERED);
			reservation.updatePayment(PaymentMethod.TRANSFER, PaymentStatus.PAID);

			reservation.updatePayment(PaymentMethod.TRANSFER, PaymentStatus.CREDIT);

			assertThat(reservation.getPaymentStatus()).isEqualTo(PaymentStatus.CREDIT);
		}

		@Test
		void settlesADebtWhenTheCustomerPaysLater() {
			Reservation reservation = aReservationIn(ReservationStatus.DELIVERED);
			reservation.updatePayment(PaymentMethod.CASH, PaymentStatus.CREDIT);

			reservation.updatePayment(PaymentMethod.CASH, PaymentStatus.PAID);

			assertThat(reservation.getPaymentStatus()).isEqualTo(PaymentStatus.PAID);
		}

		@Test
		void rejectsAMissingStatus() {
			Reservation reservation = aReservationIn(ReservationStatus.DRAFT);

			assertThatExceptionOfType(IllegalArgumentException.class)
					.isThrownBy(() -> reservation.updatePayment(PaymentMethod.CASH, null))
					.withMessageContaining("must not be null");
			assertThat(reservation.getPaymentStatus()).isEqualTo(PaymentStatus.PENDING);
		}

	}

	@Nested
	@DisplayName("fulfillment")
	class FulfillmentArrangement {

		@ParameterizedTest
		@EnumSource(value = ReservationStatus.class, names = { "DRAFT", "CONFIRMED" })
		void canBeArrangedWhileTheReservationIsStillOpen(ReservationStatus state) {
			Reservation reservation = aReservationIn(state);

			reservation.arrangeFulfillment(Fulfillment.DELIVERY, "Building 33", "until 11am");

			assertThat(reservation.getFulfillment()).isEqualTo(Fulfillment.DELIVERY);
			assertThat(reservation.getLocation()).isEqualTo("Building 33");
			assertThat(reservation.getTimeWindow()).isEqualTo("until 11am");
		}

		@ParameterizedTest
		@EnumSource(value = ReservationStatus.class, names = { "DELIVERED", "REJECTED", "RELEASED" })
		void cannotBeArrangedOnceTheReservationIsOver(ReservationStatus state) {
			Reservation reservation = aReservationIn(state);
			Fulfillment before = reservation.getFulfillment();

			assertThatExceptionOfType(DomainRuleViolationException.class)
					.isThrownBy(() -> reservation.arrangeFulfillment(Fulfillment.PICKUP, "Library", "at 3pm"))
					.withMessageContaining("cannot be arranged");
			assertThat(reservation.getFulfillment()).isEqualTo(before);
		}

		@Test
		void treatsBlankPlaceAndTimeAsStillUnknown() {
			Reservation reservation = aDraftOf(2);

			reservation.arrangeFulfillment(Fulfillment.PICKUP, "  ", null);

			assertThat(reservation.getFulfillment()).isEqualTo(Fulfillment.PICKUP);
			assertThat(reservation.getLocation()).isNull();
			assertThat(reservation.getTimeWindow()).isNull();
		}

		@Test
		void rejectsAMissingMode() {
			Reservation reservation = aDraftOf(2);

			assertThatExceptionOfType(IllegalArgumentException.class)
					.isThrownBy(() -> reservation.arrangeFulfillment(null, "Building 33", "until 11am"));
		}

	}

	@Nested
	@DisplayName("total")
	class Total {

		@Test
		void multipliesTheFrozenPriceByTheQuantity() {
			assertThat(aDraftOf(3).total()).isEqualByComparingTo(new BigDecimal("21000"));
		}

		@Test
		void isTheUnitPriceForASingleCookie() {
			assertThat(aDraftOf(1).total()).isEqualByComparingTo(SEVEN_THOUSAND_PESOS);
		}

	}

}
