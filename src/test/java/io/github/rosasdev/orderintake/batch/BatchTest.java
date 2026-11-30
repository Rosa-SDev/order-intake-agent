package io.github.rosasdev.orderintake.batch;

import java.math.BigDecimal;
import java.time.LocalDate;

import io.github.rosasdev.orderintake.product.Product;
import io.github.rosasdev.orderintake.shared.DomainRuleViolationException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Unit tests for the stock rules. No Spring context and no database: the current date and
 * the units held and delivered by reservations are passed in, so every rule is plain
 * arithmetic over values the test controls.
 */
class BatchTest {

	private static final LocalDate BAKED_ON = LocalDate.of(2026, 3, 2);

	private static final LocalDate SELLABLE_UNTIL = LocalDate.of(2026, 3, 6);

	private static final LocalDate DAY_AFTER_EXPIRY = SELLABLE_UNTIL.plusDays(1);

	private static Product aProduct() {
		return new Product("Vanilla with chocolate chips", new BigDecimal("7000"));
	}

	private static Batch aBatchOf(int quantity) {
		return new Batch(aProduct(), BAKED_ON, SELLABLE_UNTIL, quantity);
	}

	@Nested
	@DisplayName("creation")
	class Creation {

		@Test
		void startsWithNothingWrittenOff() {
			Batch batch = aBatchOf(20);

			assertThat(batch.getQuantity()).isEqualTo(20);
			assertThat(batch.getWrittenOff()).isZero();
		}

		@Test
		void acceptsABatchThatIsSellableOnlyOnTheDayItWasBaked() {
			Batch batch = new Batch(aProduct(), BAKED_ON, BAKED_ON, 20);

			assertThat(batch.getSellableUntil()).isEqualTo(BAKED_ON);
		}

		@Test
		void rejectsASellableUntilBeforeTheBakingDate() {
			LocalDate dayBeforeBaking = BAKED_ON.minusDays(1);

			assertThatExceptionOfType(IllegalArgumentException.class)
					.isThrownBy(() -> new Batch(aProduct(), BAKED_ON, dayBeforeBaking, 20))
					.withMessageContaining("must not be before");
		}

		@ParameterizedTest
		@ValueSource(ints = { 0, -1 })
		void rejectsAQuantityThatIsNotGreaterThanZero(int quantity) {
			assertThatExceptionOfType(IllegalArgumentException.class)
					.isThrownBy(() -> aBatchOf(quantity))
					.withMessageContaining("greater than zero");
		}

		@Test
		void rejectsABatchWithoutAProduct() {
			assertThatExceptionOfType(IllegalArgumentException.class)
					.isThrownBy(() -> new Batch(null, BAKED_ON, SELLABLE_UNTIL, 20))
					.withMessageContaining("product");
		}

		@Test
		void rejectsMissingDates() {
			assertThatExceptionOfType(IllegalArgumentException.class)
					.isThrownBy(() -> new Batch(aProduct(), null, SELLABLE_UNTIL, 20));
			assertThatExceptionOfType(IllegalArgumentException.class)
					.isThrownBy(() -> new Batch(aProduct(), BAKED_ON, null, 20));
		}

	}

	@Nested
	@DisplayName("freshness")
	class Freshness {

		@Test
		void isNotExpiredTheDayBeforeTheLastSellableDay() {
			assertThat(aBatchOf(20).isExpiredOn(SELLABLE_UNTIL.minusDays(1))).isFalse();
		}

		@Test
		void isNotExpiredOnTheLastSellableDayBecauseItIsInclusive() {
			assertThat(aBatchOf(20).isExpiredOn(SELLABLE_UNTIL)).isFalse();
		}

		@Test
		void isExpiredTheDayAfterTheLastSellableDay() {
			assertThat(aBatchOf(20).isExpiredOn(DAY_AFTER_EXPIRY)).isTrue();
		}

		@Test
		void rejectsAMissingDate() {
			assertThatExceptionOfType(IllegalArgumentException.class)
					.isThrownBy(() -> aBatchOf(20).isExpiredOn(null));
		}

	}

	@Nested
	@DisplayName("availability")
	class Availability {

		@ParameterizedTest(name = "{0} units, {1} held, {2} delivered -> {3} available")
		@CsvSource({
				"20, 0, 0, 20",
				"20, 3, 0, 17",
				"20, 0, 5, 15",
				"20, 3, 5, 12",
				"20, 20, 0, 0",
				"20, 0, 20, 0"
		})
		void subtractsHeldAndDeliveredUnits(int quantity, int held, int delivered, int expected) {
			assertThat(aBatchOf(quantity).available(held, delivered)).isEqualTo(expected);
		}

		@Test
		void alsoSubtractsUnitsAlreadyWrittenOff() {
			Batch batch = aBatchOf(20);
			batch.writeOff(4, 0, 10, DAY_AFTER_EXPIRY);

			assertThat(batch.available(0, 10)).isEqualTo(6);
		}

		@Test
		void surfacesInconsistentInputsAsANegativeNumberInsteadOfHidingThem() {
			assertThat(aBatchOf(20).available(15, 10)).isEqualTo(-5);
		}

		@Test
		void rejectsNegativeInputs() {
			Batch batch = aBatchOf(20);

			assertThatExceptionOfType(IllegalArgumentException.class)
					.isThrownBy(() -> batch.available(-1, 0))
					.withMessageContaining("heldUnits");
			assertThatExceptionOfType(IllegalArgumentException.class)
					.isThrownBy(() -> batch.available(0, -1))
					.withMessageContaining("deliveredUnits");
		}

	}

	@Nested
	@DisplayName("write-offs")
	class WriteOffs {

		@Test
		void recordUnsoldUnitsOfAnExpiredBatch() {
			Batch batch = aBatchOf(20);

			batch.writeOff(5, 0, 15, DAY_AFTER_EXPIRY);

			assertThat(batch.getWrittenOff()).isEqualTo(5);
			assertThat(batch.available(0, 15)).isZero();
		}

		@Test
		void areRejectedWhileTheBatchIsStillSellable() {
			Batch batch = aBatchOf(20);

			assertThatExceptionOfType(DomainRuleViolationException.class)
					.isThrownBy(() -> batch.writeOff(5, 0, 0, SELLABLE_UNTIL.minusDays(1)))
					.withMessageContaining("sellable until");
			assertThat(batch.getWrittenOff()).isZero();
		}

		@Test
		void areRejectedOnTheLastSellableDayItselfBecauseTheBatchCanStillBeSold() {
			Batch batch = aBatchOf(20);

			assertThatExceptionOfType(DomainRuleViolationException.class)
					.isThrownBy(() -> batch.writeOff(5, 0, 0, SELLABLE_UNTIL));
			assertThat(batch.getWrittenOff()).isZero();
		}

		@Test
		void cannotExceedTheUnitsThatAreFree() {
			Batch batch = aBatchOf(20);

			assertThatExceptionOfType(DomainRuleViolationException.class)
					.isThrownBy(() -> batch.writeOff(21, 0, 0, DAY_AFTER_EXPIRY))
					.withMessageContaining("only 20");
			assertThat(batch.getWrittenOff()).isZero();
		}

		@Test
		void cannotConsumeUnitsStillHeldByDraftOrConfirmedReservations() {
			Batch batch = aBatchOf(20);

			// 4 units are held by reservations nobody released, 10 were delivered:
			// only 6 are free, so writing off all 10 unsold units would leave
			// available() negative.
			assertThatExceptionOfType(DomainRuleViolationException.class)
					.isThrownBy(() -> batch.writeOff(10, 4, 10, DAY_AFTER_EXPIRY))
					.withMessageContaining("release or deliver");

			assertThat(batch.getWrittenOff()).isZero();
			assertThat(batch.available(4, 10)).isEqualTo(6);
		}

		@Test
		void canConsumeExactlyTheFreeUnitsWhileReservationsAreStillHeld() {
			Batch batch = aBatchOf(20);

			batch.writeOff(6, 4, 10, DAY_AFTER_EXPIRY);

			assertThat(batch.getWrittenOff()).isEqualTo(6);
			assertThat(batch.available(4, 10)).isZero();
		}

		@Test
		void accumulateAndTheSecondOneRespectsWhatIsLeft() {
			Batch batch = aBatchOf(20);

			batch.writeOff(8, 0, 0, DAY_AFTER_EXPIRY);
			batch.writeOff(12, 0, 0, DAY_AFTER_EXPIRY);

			assertThat(batch.getWrittenOff()).isEqualTo(20);
			assertThatExceptionOfType(DomainRuleViolationException.class)
					.isThrownBy(() -> batch.writeOff(1, 0, 0, DAY_AFTER_EXPIRY))
					.withMessageContaining("only 0");
		}

		@ParameterizedTest
		@ValueSource(ints = { 0, -1 })
		void rejectAQuantityThatIsNotGreaterThanZero(int units) {
			Batch batch = aBatchOf(20);

			assertThatExceptionOfType(IllegalArgumentException.class)
					.isThrownBy(() -> batch.writeOff(units, 0, 0, DAY_AFTER_EXPIRY))
					.withMessageContaining("greater than zero");
		}

	}

}
