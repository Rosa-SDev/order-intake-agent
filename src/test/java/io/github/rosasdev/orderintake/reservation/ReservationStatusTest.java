package io.github.rosasdev.orderintake.reservation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * The state graph, tested as a complete matrix.
 *
 * <p>All twenty-five pairs of states are listed below, four allowed and twenty-one not.
 * Spelling them out rather than deriving them from the same table the production code uses
 * is the point: the list is an independent transcription of the state diagram in
 * {@code docs/domain-model.md}, so it fails if the graph and the document ever disagree.
 */
class ReservationStatusTest {

	@ParameterizedTest(name = "{0} -> {1} allowed: {2}")
	@CsvSource({
			// the four legal transitions
			"DRAFT,     CONFIRMED, true",
			"DRAFT,     REJECTED,  true",
			"CONFIRMED, DELIVERED, true",
			"CONFIRMED, RELEASED,  true",

			// everything else out of DRAFT
			"DRAFT,     DRAFT,     false",
			"DRAFT,     DELIVERED, false",
			"DRAFT,     RELEASED,  false",

			// everything else out of CONFIRMED
			"CONFIRMED, DRAFT,     false",
			"CONFIRMED, CONFIRMED, false",
			"CONFIRMED, REJECTED,  false",

			// DELIVERED is terminal
			"DELIVERED, DRAFT,     false",
			"DELIVERED, CONFIRMED, false",
			"DELIVERED, DELIVERED, false",
			"DELIVERED, REJECTED,  false",
			"DELIVERED, RELEASED,  false",

			// REJECTED is terminal
			"REJECTED,  DRAFT,     false",
			"REJECTED,  CONFIRMED, false",
			"REJECTED,  DELIVERED, false",
			"REJECTED,  REJECTED,  false",
			"REJECTED,  RELEASED,  false",

			// RELEASED is terminal
			"RELEASED,  DRAFT,     false",
			"RELEASED,  CONFIRMED, false",
			"RELEASED,  DELIVERED, false",
			"RELEASED,  REJECTED,  false",
			"RELEASED,  RELEASED,  false"
	})
	void describesExactlyTheFourLegalTransitions(ReservationStatus from, ReservationStatus to, boolean allowed) {
		assertThat(from.canTransitionTo(to)).isEqualTo(allowed);
	}

	@Test
	void coversEveryPairOfStates() {
		int pairs = ReservationStatus.values().length * ReservationStatus.values().length;

		assertThat(pairs).as("the matrix above must list every pair").isEqualTo(25);
	}

	@ParameterizedTest
	@EnumSource(ReservationStatus.class)
	void letsNoStateTransitionToItself(ReservationStatus status) {
		assertThat(status.canTransitionTo(status)).isFalse();
	}

	@ParameterizedTest
	@EnumSource(value = ReservationStatus.class, names = { "DELIVERED", "REJECTED", "RELEASED" })
	void marksEndStatesAsTerminal(ReservationStatus status) {
		assertThat(status.isTerminal()).isTrue();
	}

	@ParameterizedTest
	@EnumSource(value = ReservationStatus.class, names = { "DRAFT", "CONFIRMED" })
	void marksStatesThatCanStillMoveAsNotTerminal(ReservationStatus status) {
		assertThat(status.isTerminal()).isFalse();
	}

	@ParameterizedTest
	@EnumSource(ReservationStatus.class)
	void rejectsANullTarget(ReservationStatus status) {
		assertThatExceptionOfType(IllegalArgumentException.class).isThrownBy(() -> status.canTransitionTo(null));
	}

}
