package io.github.rosasdev.orderintake;

import java.util.List;

import org.springframework.test.context.ActiveProfilesResolver;

/**
 * What a run of the second evaluation is told on the command line (ADR-0010):
 *
 * <pre>
 * ./mvnw test -Dtest=ExtractionRunV2Test -Deval=true -Deval.set=v2 -Deval.run=1 -Deval.profile=gemini
 * </pre>
 *
 * <ul>
 * <li>{@code eval.profile}: {@code gemini} (default) or {@code ollama}, the model to run.</li>
 * <li>{@code eval.run}: 1, 2 or 3. Required; each run is its own invocation.</li>
 * <li>{@code eval.hardware}: where a local model runs, for the report. Required with ollama.</li>
 * <li>{@code eval.delayMs}: pause between calls; by default enough for Gemini's free tier, and
 * none for a local model.</li>
 * <li>{@code eval.overwrite}: {@code true} to replace a run already written.</li>
 * </ul>
 */
public final class EvaluationSettings {

	public static final List<String> PROFILES = List.of("gemini", "ollama");

	private EvaluationSettings() {
	}

	public static String profile() {
		String profile = System.getProperty("eval.profile", "gemini");
		if (!PROFILES.contains(profile)) {
			throw new IllegalStateException("eval.profile must be one of " + PROFILES + ", but is " + profile);
		}
		return profile;
	}

	public static int run() {
		String run = System.getProperty("eval.run");
		if (run == null || !run.matches("[1-3]")) {
			throw new IllegalStateException("eval.run must be 1, 2 or 3, but is " + run);
		}
		return Integer.parseInt(run);
	}

	/** Null for a hosted model; required, and then reported, for a local one. */
	public static String hardware() {
		String hardware = System.getProperty("eval.hardware");
		if ("ollama".equals(profile()) && (hardware == null || hardware.isBlank())) {
			throw new IllegalStateException("a local model needs -Deval.hardware=\"...\" for the report, "
					+ "for example \"RTX 3050 Laptop 6 GB, 16 GB RAM\"");
		}
		return (hardware == null || hardware.isBlank()) ? null : hardware.strip();
	}

	public static long delayMs(long perHostedCall) {
		return Long.getLong("eval.delayMs", "ollama".equals(profile()) ? 0 : perHostedCall);
	}

	public static boolean overwrite() {
		return Boolean.getBoolean("eval.overwrite");
	}

	/** Activates the profile of the model under evaluation. */
	public static final class Profile implements ActiveProfilesResolver {

		@Override
		public String[] resolve(Class<?> testClass) {
			return new String[] { profile() };
		}

	}

}
