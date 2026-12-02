package io.github.rosasdev.orderintake.intake;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.rosasdev.orderintake.intake.Evaluation.Expected;
import io.github.rosasdev.orderintake.intake.EvaluationSetV2.Dataset;
import io.github.rosasdev.orderintake.intake.EvaluationSetV2.Message;
import io.github.rosasdev.orderintake.intake.EvaluationSetV2.Situation;
import io.github.rosasdev.orderintake.intake.ExtractionRun.Answer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/** The report of the second set, from made-up runs: no model, no network. */
class ExtractionReportV2Test {

	private static final LocalDate DAY = LocalDate.of(2026, 12, 3);

	private static final Dataset SET = new Dataset(List.of("Chocolate"),
			"A language model of another family than the evaluated ones, in three styles C1-C3; see ADR-0010",
			List.of(new Situation(4, Intent.RESERVE, "Pedir que te guarde galletas"),
					new Situation(2, Intent.PRICE, "Preguntar el precio"),
					new Situation(12, Intent.PICKUP, "Avisar que vas a recoger la tuya")),
			List.of(new Message(1, "C1", 4, false, "guardame 2 de chocolate",
					new Expected(Intent.RESERVE, "Chocolate", 2, null, null, null, null, null)),
					new Message(2, "C2", 2, false, "a como estan",
							new Expected(Intent.PRICE, null, null, null, null, null, null, null)),
					new Message(3, "C1", 12, true, "ya voy llegando",
							new Expected(Intent.LOGISTICS, null, null, null, null, null, null, null))));

	private static MessageInterpretation reserve(int quantity) {
		return new MessageInterpretation(Intent.RESERVE, "Chocolate", quantity, null, null, null, null, false);
	}

	private static MessageInterpretation only(Intent intent) {
		return new MessageInterpretation(intent, null, null, null, null, null, null, false);
	}

	private static ExtractionRun run(String profile, String model, int number, MessageInterpretation first) {
		return new ExtractionRun("v2", number, profile, model, DAY.minusDays(3 - number), "a".repeat(64),
				"ollama".equals(profile) ? "RTX 3050 6 GB, 16 GB RAM" : null,
				List.of(new Answer(1, first), new Answer(2, only(Intent.PRICE)), new Answer(3, only(Intent.PICKUP))));
	}

	/** Gemini right, wrong, right on the order; always right on the question. */
	private static List<ExtractionRun> geminiRuns() {
		return List.of(run("gemini", "gemini-x", 1, reserve(2)), run("gemini", "gemini-x", 2, reserve(3)),
				run("gemini", "gemini-x", 3, reserve(2)));
	}

	private static String report(Map<String, List<ExtractionRun>> runs, Map<Integer, Expected> blind) {
		return ExtractionReportV2.report(SET, runs, blind, DAY);
	}

	@Test
	void saysWhoWroteTheMessagesInItsFirstLine() {
		String report = report(Map.of(), Map.of());

		assertThat(report.lines().findFirst()).hasValue(
				"> Messages written by a language model of another family than the evaluated ones, in three styles C1-C3; see ADR-0010");
		assertThat(report).contains("No runs yet.").contains("3 in 2 styles; 1 ambiguous, reported apart; 2 count");
	}

	@Test
	void givesTheMeanRangeAndIntervalOfTheRuns() {
		String report = report(Map.of("gemini", geminiRuns()), Map.of());

		// 2, 1 and 2 of the 2 counted messages right.
		assertThat(report).contains("| `gemini-x` | gemini | 3 of 3 | **83.3%** | 50.0% – 100.0% |")
			.contains("| not met (2 of 3 runs) |")
			.contains("| 2 | 2026-12-02 | 1 of 2 (50.0%) |");
		Statistics.Interval interval = Statistics.wilson(5.0 / 3, 2);
		assertThat(report).contains(String.format(java.util.Locale.ROOT, "%.1f%% – %.1f%%", interval.low() * 100,
				interval.high() * 100));
	}

	@Test
	void listsTheMessagesWhoseAnswerChangedAndWhetherTheMetricFlipped() {
		String report = report(Map.of("gemini", geminiRuns()), Map.of());

		assertThat(report).contains("1 of 3. **Flips**")
			.contains("| 1 | guardame 2 de chocolate | RESERVE 2 Chocolate / RESERVE 3 Chocolate / RESERVE 2 Chocolate | yes |")
			.contains("- **1** (C1, 1 of 3 runs). \"guardame 2 de chocolate\" — quantity: expected 2, got 3");
	}

	@Test
	void breaksDownByStyleAndKeepsAmbiguousMessagesApart() {
		String report = report(Map.of("gemini", geminiRuns()), Map.of());

		assertThat(report).contains("| C1 | 1 | 66.7% |")
			.contains("| C2 | 1 | 100.0% |")
			.contains("| 3 | ya voy llegando | PICKUP | LOGISTICS | PICKUP / PICKUP / PICKUP |");
	}

	@Test
	void comparesTwoModelsAgainstTheNoiseOfTheirRuns() {
		Map<String, List<ExtractionRun>> runs = new LinkedHashMap<>();
		runs.put("gemini", geminiRuns());
		runs.put("ollama", List.of(run("ollama", "qwen-x", 1, reserve(2)), run("ollama", "qwen-x", 2, reserve(2)),
				run("ollama", "qwen-x", 3, reserve(2))));

		String report = report(runs, Map.of());

		assertThat(report).contains("`qwen-x` is ahead of `gemini-x` by 0.3 messages on average; the widest spread "
				+ "between runs of one model is 1 messages. The gap is not larger than the noise")
			.contains("- Hardware: RTX 3050 6 GB, 16 GB RAM");
	}

	@Test
	void reportsTheAgreementOfTheBlindLabelsOnceThereAreSome() {
		Map<Integer, Expected> blind = Map.of(1, new Expected(Intent.RESERVE, "Chocolate", 2, null, null, null, null, null),
				2, new Expected(Intent.AVAILABILITY, null, null, null, null, null, null, null));

		String withLabels = report(Map.of(), blind);

		assertThat(report(Map.of(), Map.of())).contains("Not reported yet: the blind labels are not written.");
		assertThat(withLabels).contains("on 2 messages")
			.contains("| intent | 1 of 2 (50.0%) |")
			.contains("| quantity | 2 of 2 (100.0%) |")
			.contains("- **2** intent: set `PRICE`, blind `AVAILABILITY`")
			.contains("Cohen's kappa on the intent: 0.33.");
	}

	@Test
	void refusesToAverageRunsOfDifferentModelsOrPrompts() {
		List<ExtractionRun> mixed = List.of(run("gemini", "gemini-x", 1, reserve(2)), run("gemini", "gemini-y", 2, reserve(2)));

		assertThatIllegalStateException().isThrownBy(() -> report(Map.of("gemini", mixed), Map.of()))
			.withMessageContaining("cannot be averaged");
	}

	@Test
	void refusesARunThatMissesAMessageOrRepeatsANumber() {
		ExtractionRun partial = new ExtractionRun("v2", 1, "gemini", "gemini-x", DAY, "a".repeat(64), null,
				List.of(new Answer(1, reserve(2))));

		assertThatIllegalStateException().isThrownBy(() -> report(Map.of("gemini", List.of(partial)), Map.of()))
			.withMessageContaining("exactly the messages");
		assertThatIllegalStateException()
			.isThrownBy(() -> report(Map.of("gemini", List.of(run("gemini", "gemini-x", 1, reserve(2)),
					run("gemini", "gemini-x", 1, reserve(2)))), Map.of()))
			.withMessageContaining("twice");
	}

	@Test
	void writesAndReadsRunsWithoutOverwritingOne(@TempDir Path folder) {
		ExtractionRun first = run("gemini", "gemini-x", 1, reserve(2));
		first.write(folder, false);
		run("ollama", "qwen-x", 2, null).write(folder, false);

		assertThatIllegalStateException().isThrownBy(() -> first.write(folder, false)).withMessageContaining("overwrite");
		Map<String, List<ExtractionRun>> read = ExtractionRun.readAll(folder);
		assertThat(read).containsOnlyKeys("gemini", "ollama");
		assertThat(read.get("gemini")).containsExactly(first);
		assertThat(read.get("ollama").getFirst().answers().getFirst().interpretation()).isNull();
	}

}
