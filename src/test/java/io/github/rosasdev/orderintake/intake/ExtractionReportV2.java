package io.github.rosasdev.orderintake.intake;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import io.github.rosasdev.orderintake.intake.Evaluation.Expected;
import io.github.rosasdev.orderintake.intake.EvaluationSetV2.Dataset;
import io.github.rosasdev.orderintake.intake.EvaluationSetV2.Message;
import io.github.rosasdev.orderintake.intake.ExtractionRun.Answer;
import io.github.rosasdev.orderintake.intake.Statistics.Interval;

/**
 * Turns the runs of the second set into {@code docs/evaluation-report-v2.md} (ADR-0010): for each
 * model the mean and range of its runs, a 95% Wilson interval, the messages whose answer changed
 * between runs, the breakdown by style, the ambiguous messages apart, and the agreement between
 * labellers. Reads files only, and is tested on made-up runs.
 */
final class ExtractionReportV2 {

	private ExtractionReportV2() {
	}

	static String report(Dataset set, Map<String, List<ExtractionRun>> runs, Map<Integer, Expected> blind,
			LocalDate today) {
		List<Message> counted = set.messages().stream().filter(message -> !message.ambiguous()).toList();
		StringBuilder out = new StringBuilder();
		out.append("> Messages written by ").append(firstLetterLower(set.writtenBy())).append("\n\n");
		out.append("# Extraction evaluation, second set\n\n");
		out.append("- Date of this report: ").append(today).append('\n');
		out.append("- Messages: ").append(set.messages().size()).append(" in ")
			.append(set.messages().stream().map(Message::author).distinct().count()).append(" styles; ")
			.append(set.messages().size() - counted.size()).append(" ambiguous, reported apart; ")
			.append(counted.size()).append(" count in the main metric\n");
		out.append("- Main metric: intent and quantity both right; gate ")
			.append(percent(Evaluation.TARGET)).append(" ([ADR-0004](adr/0004-evaluate-extraction-with-a-fixed-message-set.md))\n\n");
		out.append("Generated from the raw runs in `docs/evaluation-v2/extraction/` by `WriteExtractionReportV2Test`; see ")
			.append("[ADR-0010](adr/0010-evaluate-with-more-messages-repeated-runs-and-a-second-model.md). ")
			.append("The interval is a 95% Wilson interval on the mean of the runs over the counted messages: ")
			.append("runs repeat the same messages, so they are not counted as more trials.\n\n");

		Map<String, Summary> summaries = new LinkedHashMap<>();
		runs.forEach((profile, ofProfile) -> summaries.put(profile, summarize(set, counted, profile, ofProfile)));
		summaryTable(out, summaries, counted.size());
		comparison(out, summaries);
		summaries.values().forEach(summary -> modelSection(out, set, counted, summary));
		agreementSection(out, set, blind);
		return out.toString();
	}

	private static Summary summarize(Dataset set, List<Message> counted, String profile, List<ExtractionRun> runs) {
		if (runs.isEmpty()) {
			throw new IllegalArgumentException("profile " + profile + " has no runs");
		}
		ExtractionRun first = runs.getFirst();
		Set<Integer> numbers = new HashSet<>();
		Set<Integer> ids = set.messages().stream().map(Message::id).collect(Collectors.toSet());
		for (ExtractionRun run : runs) {
			if (!numbers.add(run.run())) {
				throw new IllegalStateException(profile + " has run " + run.run() + " twice");
			}
			if (!Objects.equals(run.model(), first.model()) || !Objects.equals(run.promptSha256(), first.promptSha256())) {
				throw new IllegalStateException(profile + ": run " + run.run() + " used another model or prompt than run "
						+ first.run() + "; runs that differ cannot be averaged");
			}
			Set<Integer> answered = run.answers().stream().map(Answer::id).collect(Collectors.toSet());
			if (!answered.equals(ids)) {
				throw new IllegalStateException(profile + ": run " + run.run() + " does not answer exactly the messages of the set");
			}
		}
		List<Map<Integer, MessageInterpretation>> answers = runs.stream()
			.map(run -> {
				Map<Integer, MessageInterpretation> byId = new LinkedHashMap<>();
				run.answers().forEach(answer -> byId.put(answer.id(), answer.interpretation()));
				return byId;
			})
			.toList();
		List<Integer> successes = answers.stream()
			.map(byId -> (int) counted.stream().filter(message -> mainRight(message.expected(), byId.get(message.id()))).count())
			.toList();
		return new Summary(profile, first.model(), runs, answers, successes);
	}

	private static void summaryTable(StringBuilder out, Map<String, Summary> summaries, int counted) {
		out.append("## Summary\n\n");
		if (summaries.isEmpty()) {
			out.append("No runs yet.\n\n");
			return;
		}
		out.append("| Model | Profile | Runs | Mean | Range | 95% interval | Gate |\n|---|---|---|---|---|---|---|\n");
		summaries.values().forEach(summary -> {
			Interval interval = Statistics.wilson(summary.meanSuccesses(), counted);
			out.append("| `").append(summary.model()).append("` | ").append(summary.profile()).append(" | ")
				.append(summary.runs().size()).append(" of ").append(ExtractionRun.RUNS).append(" | **")
				.append(percent(summary.meanSuccesses() / counted)).append("** | ")
				.append(percent(summary.minSuccesses() / (double) counted)).append(" – ")
				.append(percent(summary.maxSuccesses() / (double) counted)).append(" | ")
				.append(percent(interval.low())).append(" – ").append(percent(interval.high())).append(" | ")
				.append(gate(summary, counted)).append(" |\n");
		});
		out.append('\n');
	}

	private static String gate(Summary summary, int counted) {
		boolean mean = summary.meanSuccesses() / counted >= Evaluation.TARGET;
		long runsMeeting = summary.successes().stream().filter(s -> (double) s / counted >= Evaluation.TARGET).count();
		return (mean ? "met" : "not met") + " (" + runsMeeting + " of " + summary.runs().size() + " runs)";
	}

	/** ADR-0010: when runs of a model differ more than the models do, the comparison says nothing. */
	private static void comparison(StringBuilder out, Map<String, Summary> summaries) {
		if (summaries.size() < 2) {
			return;
		}
		List<Summary> all = new ArrayList<>(summaries.values());
		all.sort(Comparator.comparingDouble(Summary::meanSuccesses).reversed());
		Summary best = all.getFirst();
		Summary next = all.get(1);
		double gap = best.meanSuccesses() - next.meanSuccesses();
		int widest = all.stream().mapToInt(summary -> summary.maxSuccesses() - summary.minSuccesses()).max().orElse(0);
		out.append("## Comparison\n\n");
		out.append(String.format(Locale.ROOT, "`%s` is ahead of `%s` by %.1f messages on average; the widest spread "
				+ "between runs of one model is %d messages. ", best.model(), next.model(), gap, widest));
		out.append((gap > widest) ? "The gap is larger than the noise of the runs.\n\n"
				: "The gap is not larger than the noise of the runs, so this set does not tell the models apart.\n\n");
	}

	private static void modelSection(StringBuilder out, Dataset set, List<Message> counted, Summary summary) {
		ExtractionRun first = summary.runs().getFirst();
		out.append("## `").append(summary.model()).append("` (").append(summary.profile()).append(")\n\n");
		if (first.hardware() != null) {
			out.append("- Hardware: ").append(first.hardware()).append('\n');
		}
		out.append("- Prompt: SHA-256 `").append(first.promptSha256(), 0, 12).append("…`\n\n");

		out.append("| Run | Date | Intent and quantity |\n|---|---|---|\n");
		for (int i = 0; i < summary.runs().size(); i++) {
			out.append("| ").append(summary.runs().get(i).run()).append(" | ").append(summary.runs().get(i).date())
				.append(" | ").append(summary.successes().get(i)).append(" of ").append(counted.size()).append(" (")
				.append(percent(summary.successes().get(i) / (double) counted.size())).append(") |\n");
		}

		out.append("\n### By field\n\nMean of the runs, over the counted messages.\n\n| Field | Right |\n|---|---|\n");
		for (String field : Evaluation.fieldsRight(counted.getFirst().expected(), null).keySet()) {
			out.append("| ").append(field).append(" | ")
				.append(percent(meanShare(summary, counted, (message, answer) -> Evaluation
					.fieldsRight(message.expected(), answer).get(field))))
				.append(" |\n");
		}

		out.append("\n### By style\n\n| Style | Messages | Intent and quantity |\n|---|---|---|\n");
		Map<String, List<Message>> byStyle = new TreeMap<>(counted.stream().collect(Collectors.groupingBy(Message::author)));
		byStyle.forEach((style, messages) -> out.append("| ").append(style).append(" | ").append(messages.size())
			.append(" | ").append(percent(meanShare(summary, messages,
					(message, answer) -> mainRight(message.expected(), answer))))
			.append(" |\n"));

		out.append("\n### Messages whose answer changed between runs\n\n");
		List<Message> unstable = set.messages()
			.stream()
			.filter(message -> summary.answers().stream().map(byId -> byId.get(message.id())).distinct().count() > 1)
			.toList();
		if (summary.runs().size() < 2) {
			out.append("Needs at least two runs.\n");
		}
		else if (unstable.isEmpty()) {
			out.append("None: every run gave the same answer to every message.\n");
		}
		else {
			out.append(unstable.size()).append(" of ").append(set.messages().size())
				.append(". **Flips** marks those where the main metric changed.\n\n| Id | Message | Answers by run | Flips |\n|---|---|---|---|\n");
			for (Message message : unstable) {
				Set<Boolean> outcomes = summary.answers()
					.stream()
					.map(byId -> mainRight(message.expected(), byId.get(message.id())))
					.collect(Collectors.toSet());
				out.append("| ").append(message.id()).append(" | ").append(cell(message.message())).append(" | ")
					.append(summary.answers().stream().map(byId -> brief(byId.get(message.id()))).collect(Collectors.joining(" / ")))
					.append(" | ").append((outcomes.size() > 1) ? "yes" : "").append(" |\n");
			}
		}

		out.append("\n### Wrong answers\n\nCounted messages with intent or quantity wrong in at least one run.\n\n");
		List<String> wrong = new ArrayList<>();
		for (Message message : counted) {
			List<MessageInterpretation> missed = summary.answers()
				.stream()
				.map(byId -> byId.get(message.id()))
				.filter(answer -> !mainRight(message.expected(), answer))
				.toList();
			if (!missed.isEmpty()) {
				wrong.add("- **" + message.id() + "** (" + message.author() + ", " + missed.size() + " of "
						+ summary.runs().size() + " runs). \"" + message.message() + "\" — "
						+ Evaluation.describeWrong(message.expected(), missed.getFirst()));
			}
		}
		out.append(wrong.isEmpty() ? "None." : String.join("\n", wrong)).append("\n");

		out.append("\n### Ambiguous messages\n\nNot in the main metric. The writer's situation and the label are "
				+ "both shown, and the answer of each run.\n\n| Id | Message | Situation | Label | Answers by run |\n|---|---|---|---|---|\n");
		set.messages().stream().filter(Message::ambiguous).forEach(message -> out.append("| ").append(message.id())
			.append(" | ").append(cell(message.message())).append(" | ").append(set.situationOf(message).intent())
			.append(" | ").append(message.expected().intent())
			.append(message.expected().quantity() == null ? "" : " " + message.expected().quantity()).append(" | ")
			.append(summary.answers().stream().map(byId -> brief(byId.get(message.id()))).collect(Collectors.joining(" / ")))
			.append(" |\n"));
		out.append('\n');
	}

	private static void agreementSection(StringBuilder out, Dataset set, Map<Integer, Expected> blind) {
		out.append("## Agreement between labellers\n\n");
		List<Message> compared = set.messages().stream().filter(message -> blind.containsKey(message.id())).toList();
		if (compared.isEmpty()) {
			out.append("Not reported yet: the blind labels are not written.\n");
			return;
		}
		out.append("The labels of the set against the project author's blind labels, on ").append(compared.size())
			.append(" messages. Place and time agree when the words of either label are in the other.\n\n");
		out.append("| Field | Agree |\n|---|---|\n");
		Map<String, Integer> agreed = new LinkedHashMap<>();
		List<String> disagreements = new ArrayList<>();
		for (Message message : compared) {
			Expected theirs = blind.get(message.id());
			Evaluation.agreement(message.expected(), theirs).forEach((field, same) -> {
				agreed.merge(field, same ? 1 : 0, Integer::sum);
				if (!same) {
					disagreements.add("- **" + message.id() + "** " + field + ": set " + valueOf(message.expected(), field)
							+ ", blind " + valueOf(theirs, field));
				}
			});
		}
		agreed.forEach((field, count) -> out.append("| ").append(field).append(" | ").append(count).append(" of ")
			.append(compared.size()).append(" (").append(percent(count / (double) compared.size())).append(") |\n"));
		double kappa = Statistics.kappa(compared.stream().map(message -> message.expected().intent()).toList(),
				compared.stream().map(message -> blind.get(message.id()).intent()).toList());
		out.append(String.format(Locale.ROOT, "%nCohen's kappa on the intent: %.2f.%n%n", kappa));
		out.append(disagreements.isEmpty() ? "No disagreements.\n" : String.join("\n", disagreements) + "\n");
	}

	private static String valueOf(Expected label, String field) {
		Object value = switch (field) {
			case "intent" -> label.intent();
			case "quantity" -> label.quantity();
			case "product" -> label.product();
			case "fulfillment" -> label.fulfillment();
			case "location" -> label.location();
			case "timeWindow" -> label.timeWindow();
			case "paymentMethod" -> label.paymentMethod();
			case "creditRequested" -> Boolean.TRUE.equals(label.creditRequested());
			default -> throw new IllegalArgumentException(field);
		};
		return (value == null) ? "absent" : "`" + value + "`";
	}

	private static double meanShare(Summary summary, List<Message> messages, Scorer scorer) {
		return summary.answers()
			.stream()
			.mapToDouble(byId -> messages.stream().filter(message -> scorer.right(message, byId.get(message.id()))).count()
					/ (double) messages.size())
			.average()
			.orElse(0);
	}

	static boolean mainRight(Expected expected, MessageInterpretation answer) {
		Map<String, Boolean> fields = Evaluation.fieldsRight(expected, answer);
		return fields.get("intent") && fields.get("quantity");
	}

	/** An answer in a few words, for a table cell. */
	static String brief(MessageInterpretation answer) {
		if (answer == null) {
			return "invalid";
		}
		List<String> parts = new ArrayList<>();
		parts.add(String.valueOf(answer.intent()));
		Predicate<Object> present = Objects::nonNull;
		for (Object value : new Object[] { answer.quantity(), answer.product(), answer.fulfillment(), answer.location(),
				answer.timeWindow(), answer.paymentMethod() }) {
			if (present.test(value)) {
				parts.add(String.valueOf(value));
			}
		}
		if (answer.creditRequested()) {
			parts.add("credit");
		}
		return cell(String.join(" ", parts));
	}

	private static String cell(String text) {
		return text.replace("|", "\\|").replace("\n", " ");
	}

	private static String firstLetterLower(String text) {
		return text.isEmpty() ? text : Character.toLowerCase(text.charAt(0)) + text.substring(1);
	}

	private static String percent(double share) {
		return String.format(Locale.ROOT, "%.1f%%", share * 100);
	}

	@FunctionalInterface
	private interface Scorer {

		boolean right(Message message, MessageInterpretation answer);

	}

	private record Summary(String profile, String model, List<ExtractionRun> runs,
			List<Map<Integer, MessageInterpretation>> answers, List<Integer> successes) {

		double meanSuccesses() {
			return this.successes.stream().mapToInt(Integer::intValue).average().orElse(0);
		}

		int minSuccesses() {
			return this.successes.stream().mapToInt(Integer::intValue).min().orElse(0);
		}

		int maxSuccesses() {
			return this.successes.stream().mapToInt(Integer::intValue).max().orElse(0);
		}

	}

}
