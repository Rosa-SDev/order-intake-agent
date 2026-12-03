package io.github.rosasdev.orderintake.agent;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;
import java.util.stream.IntStream;

import io.github.rosasdev.orderintake.agent.AgentReportV2.Verdict;
import io.github.rosasdev.orderintake.agent.AgentRun.Outcome;
import io.github.rosasdev.orderintake.intake.Evaluation.Expected;
import io.github.rosasdev.orderintake.intake.EvaluationSetV2.Dataset;
import io.github.rosasdev.orderintake.intake.EvaluationSetV2.Message;
import io.github.rosasdev.orderintake.intake.EvaluationSetV2.Situation;
import io.github.rosasdev.orderintake.intake.Intent;
import io.github.rosasdev.orderintake.message.MessageStatus;
import io.github.rosasdev.orderintake.message.ReviewReason;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/** The rule of ADR-0010 for the question of ADR-0005, and the report, on made-up runs. */
class AgentReportV2Test {

	private static final String VANILLA = "Vainilla con chips";

	private static final LocalDate DAY = LocalDate.of(2026, 12, 3);

	/** Thirty complete orders of two cookies each, and one question. */
	private static final Dataset SET = new Dataset(List.of(VANILLA, "Chocolate"),
			"A language model of another family than the evaluated ones, in three styles C1-C3; see ADR-0010",
			List.of(new Situation(4, Intent.RESERVE, "Pedir que te guarde galletas"),
					new Situation(2, Intent.PRICE, "Preguntar el precio")),
			messages());

	private static List<Message> messages() {
		List<Message> messages = new ArrayList<>(IntStream.rangeClosed(1, 30)
			.mapToObj(id -> new Message(id, "C" + (1 + id % 3), 4, false, "guardame 2 numero " + id,
					new Expected(Intent.RESERVE, null, 2, null, null, null, null, null)))
			.toList());
		messages.add(new Message(31, "C1", 2, false, "a como estan",
				new Expected(Intent.PRICE, null, null, null, null, null, null, null)));
		return messages;
	}

	private static Outcome drafted(int id) {
		return new Outcome(id, MessageStatus.DRAFTED, null, VANILLA, 2);
	}

	private static Outcome differed(int id) {
		return new Outcome(id, MessageStatus.NEEDS_OWNER, ReviewReason.READINGS_DISAGREE, null, null);
	}

	private static Outcome asked(int id) {
		return new Outcome(id, MessageStatus.AWAITING_CUSTOMER, null, null, null);
	}

	private static AgentRun run(int number, IntFunction<Outcome> outcome) {
		return new AgentRun("v2", number, "gemini", "gemini-x", DAY.minusDays(3 - number), "a".repeat(64), null,
				VANILLA, IntStream.rangeClosed(1, 30).mapToObj(outcome).toList(), 0);
	}

	private static Map<String, List<AgentRun>> gemini(AgentRun... runs) {
		Map<String, List<AgentRun>> byProfile = new LinkedHashMap<>();
		byProfile.put("gemini", List.of(runs));
		return byProfile;
	}

	@Test
	void removesTheSecondCallWhenTheReadingsNeverDifferInThirtyOrdersOfEveryRun() {
		var decision = AgentReportV2.decide(gemini(run(1, AgentReportV2Test::drafted), run(2, AgentReportV2Test::drafted),
				run(3, AgentReportV2Test::drafted)));

		assertThat(decision.verdict()).isEqualTo(Verdict.REMOVE);
	}

	@Test
	void keepsItWhenTheReadingsDifferOnce() {
		var decision = AgentReportV2.decide(gemini(run(1, AgentReportV2Test::drafted),
				run(2, id -> (id == 7) ? differed(id) : drafted(id))));

		assertThat(decision.verdict()).isEqualTo(Verdict.KEEP);
		assertThat(decision.reason()).contains("differed 1 times");
	}

	@Test
	void decidesNothingWithoutThreeRunsOrWithFewerThanThirtyCompared() {
		assertThat(AgentReportV2.decide(Map.of()).verdict()).isEqualTo(Verdict.UNDECIDED);

		var twoRuns = AgentReportV2.decide(gemini(run(1, AgentReportV2Test::drafted), run(2, AgentReportV2Test::drafted)));
		assertThat(twoRuns.verdict()).isEqualTo(Verdict.UNDECIDED);
		assertThat(twoRuns.reason()).contains("gemini has 2 of 3 runs");

		var oneAsked = AgentReportV2.decide(gemini(run(1, AgentReportV2Test::drafted), run(2, AgentReportV2Test::drafted),
				run(3, id -> (id == 1) ? asked(id) : drafted(id))));
		assertThat(oneAsked.verdict()).isEqualTo(Verdict.UNDECIDED);
		assertThat(oneAsked.reason()).contains("run 3 compared 29 orders, fewer than 30");
	}

	@Test
	void reportsTheRunsTheCasesAndTheOtherOutcomes() {
		String report = AgentReportV2.report(SET, gemini(run(1, id -> switch (id) {
			case 7 -> differed(id);
			case 8 -> asked(id);
			case 9 -> new Outcome(id, MessageStatus.DRAFTED, null, VANILLA, 3);
			default -> drafted(id);
		})), Map.of(), DAY);

		assertThat(report.lines().findFirst()).hasValue(
				"> Messages written by a language model of another family than the evaluated ones, in three styles C1-C3; see ADR-0010");
		assertThat(report).contains("- Complete orders: 30 of 31 messages, with `Vainilla con chips` the only flavor on sale")
			.contains("**Keep the second call**: the two readings differed 1 times")
			.contains("| `gemini-x` | 1 | 2026-12-01 | 29 of 30 | 27 | 1 | 0 |")
			.contains("- `gemini-x` run 1, **7**: \"guardame 2 numero 7\" (labelled 2)")
			.contains("- `gemini-x` run 1: 1 AWAITING_CUSTOMER");
	}

	@Test
	void listsPendingRunsWithTheirReasonWithoutBlockingAVerdictToKeep() {
		Map<String, List<AgentRun>> runs = new LinkedHashMap<>();
		runs.put("gemini", List.of(run(1, AgentReportV2Test::drafted)));
		runs.put("ollama", List.of(new AgentRun("v2", 2, "ollama", "qwen-x", DAY, "a".repeat(64), "laptop", VANILLA,
				IntStream.rangeClosed(1, 30).mapToObj(id -> (id == 9) ? differed(id) : drafted(id)).toList(), 0)));

		String report = AgentReportV2.report(SET, runs, Map.of("gemini", "free daily quota exhausted"), DAY);

		assertThat(report).contains("**Keep the second call**")
			.contains("- `gemini-x`: runs 2 and 3, free daily quota exhausted")
			.contains("- `qwen-x`: runs 1 and 3, not run yet")
			.contains("They cannot change the decision");
	}

	@Test
	void saysSoWhenThereAreNoRuns() {
		assertThat(AgentReportV2.report(SET, Map.of(), Map.of(), DAY)).contains("**Undecided**: there are no runs yet.")
			.contains("No runs yet.");
	}

	@Test
	void refusesToPutTogetherRunsOfDifferentModels() {
		AgentRun other = new AgentRun("v2", 2, "gemini", "gemini-y", DAY, "a".repeat(64), null, VANILLA, List.of(), 0);

		assertThatIllegalStateException()
			.isThrownBy(() -> AgentReportV2.report(SET, gemini(run(1, AgentReportV2Test::drafted), other), Map.of(), DAY))
			.withMessageContaining("cannot be put together");
	}

	@Test
	void writesAndReadsRuns(@TempDir Path folder) {
		AgentRun first = run(1, AgentReportV2Test::drafted);
		first.write(folder, false);

		assertThat(AgentRun.readAll(folder)).containsExactly(Map.entry("gemini", List.of(first)));
		assertThatIllegalStateException().isThrownBy(() -> first.write(folder, false));
	}

}
