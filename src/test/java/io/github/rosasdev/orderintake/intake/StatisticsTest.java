package io.github.rosasdev.orderintake.intake;

import java.util.List;

import io.github.rosasdev.orderintake.intake.Statistics.Interval;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.within;

class StatisticsTest {

	/** Reference values from the formula of Wilson (1927), as statistics packages give them. */
	@Test
	void givesTheWilsonIntervalOfKnownCases() {
		Interval ninetyOfHundred = Statistics.wilson(90, 100);
		assertThat(ninetyOfHundred.low()).isCloseTo(0.8256, within(0.0005));
		assertThat(ninetyOfHundred.high()).isCloseTo(0.9448, within(0.0005));

		Interval half = Statistics.wilson(5, 10);
		assertThat(half.low()).isCloseTo(0.2366, within(0.0005));
		assertThat(half.high()).isCloseTo(0.7634, within(0.0005));
	}

	@Test
	void staysWithinZeroAndOneAtTheEdges() {
		Interval all = Statistics.wilson(98, 98);
		assertThat(all.high()).isCloseTo(1, within(1e-9));
		assertThat(all.low()).isCloseTo(0.9623, within(0.0005));

		assertThat(Statistics.wilson(0, 98).low()).isZero();
	}

	@Test
	void acceptsTheMeanOfSeveralRuns() {
		Interval mean = Statistics.wilson(88.0 + 2.0 / 3, 98);

		assertThat(mean.low()).isLessThan((88.0 + 2.0 / 3) / 98).isGreaterThan(0.8);
	}

	@Test
	void refusesImpossibleCounts() {
		assertThatIllegalArgumentException().isThrownBy(() -> Statistics.wilson(1, 0));
		assertThatIllegalArgumentException().isThrownBy(() -> Statistics.wilson(11, 10));
	}

	@Test
	void givesKappaOfAKnownTable() {
		// 20 items: both say yes 7, both no 9, they differ 4 times; p_o = 0.8, p_e = 0.505.
		List<String> one = List.of("y", "y", "y", "y", "y", "y", "y", "y", "y", "n", "n", "n", "n", "n", "n", "n",
				"n", "n", "n", "n");
		List<String> other = List.of("y", "y", "y", "y", "y", "y", "y", "n", "n", "y", "y", "n", "n", "n", "n", "n",
				"n", "n", "n", "n");

		assertThat(Statistics.kappa(one, other)).isCloseTo(0.596, within(0.001));
	}

	@Test
	void givesOneForFullAgreementAndZeroForChance() {
		assertThat(Statistics.kappa(List.of("a", "b", "c"), List.of("a", "b", "c"))).isEqualTo(1);
		assertThat(Statistics.kappa(List.of("a", "a"), List.of("a", "a"))).isEqualTo(1);
		assertThat(Statistics.kappa(List.of("a", "b", "a", "b"), List.of("a", "a", "b", "b"))).isZero();
	}

}
