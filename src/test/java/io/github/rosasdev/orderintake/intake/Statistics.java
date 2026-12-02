package io.github.rosasdev.orderintake.intake;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** The little statistics the second evaluation reports (ADR-0010). Plain code, tested like any other. */
final class Statistics {

	/** For a 95% interval. */
	private static final double Z = 1.959963984540054;

	private Statistics() {
	}

	/**
	 * The 95% Wilson score interval for a share of {@code successes} in {@code trials}. Unlike the
	 * plain ± interval, it stays within 0 and 1 and is honest near them, where these accuracies are.
	 *
	 * @param successes may be fractional, as the mean of several runs over the same messages
	 */
	static Interval wilson(double successes, int trials) {
		if (trials <= 0) {
			throw new IllegalArgumentException("an interval needs at least one trial");
		}
		if (successes < 0 || successes > trials) {
			throw new IllegalArgumentException("successes must be between 0 and " + trials + ", but were " + successes);
		}
		double p = successes / trials;
		double z2 = Z * Z;
		double centre = (p + z2 / (2 * trials)) / (1 + z2 / trials);
		double half = Z / (1 + z2 / trials) * Math.sqrt(p * (1 - p) / trials + z2 / (4.0 * trials * trials));
		return new Interval(Math.max(0, centre - half), Math.min(1, centre + half));
	}

	/**
	 * Cohen's kappa: how much two raters agree beyond what their own label frequencies would
	 * give by chance. 1 is full agreement, 0 is chance; when chance alone already agrees fully, it is
	 * 1 if they agree and 0 otherwise.
	 */
	static <T> double kappa(List<T> one, List<T> other) {
		if (one.size() != other.size() || one.isEmpty()) {
			throw new IllegalArgumentException("kappa needs two lists of the same, non-zero length");
		}
		int n = one.size();
		Map<T, Integer> countsOne = new HashMap<>();
		Map<T, Integer> countsOther = new HashMap<>();
		int agreed = 0;
		for (int i = 0; i < n; i++) {
			countsOne.merge(one.get(i), 1, Integer::sum);
			countsOther.merge(other.get(i), 1, Integer::sum);
			agreed += Objects.equals(one.get(i), other.get(i)) ? 1 : 0;
		}
		double observed = (double) agreed / n;
		double chance = countsOne.entrySet()
			.stream()
			.mapToDouble(entry -> (double) entry.getValue() / n * countsOther.getOrDefault(entry.getKey(), 0) / n)
			.sum();
		if (chance >= 1) {
			return (observed >= 1) ? 1 : 0;
		}
		return (observed - chance) / (1 - chance);
	}

	record Interval(double low, double high) {
	}

}
