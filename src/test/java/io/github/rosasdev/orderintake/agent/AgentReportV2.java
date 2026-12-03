package io.github.rosasdev.orderintake.agent;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import io.github.rosasdev.orderintake.agent.AgentRun.Outcome;
import io.github.rosasdev.orderintake.intake.EvaluationSetV2;
import io.github.rosasdev.orderintake.intake.EvaluationSetV2.Dataset;
import io.github.rosasdev.orderintake.intake.EvaluationSetV2.Message;
import io.github.rosasdev.orderintake.message.MessageStatus;

/**
 * Turns the agent runs of the second set into {@code docs/agent-evaluation-report-v2.md}, and
 * applies the rule ADR-0010 fixed for the question of ADR-0005 before there was any data: if the
 * two readings of an order never differ, in at least {@value #MIN_COMPARED} compared orders in
 * every run, the second call goes; if they differ even once, it stays.
 */
final class AgentReportV2 {

	static final int MIN_COMPARED = 30;

	private AgentReportV2() {
	}

	enum Verdict {

		/** The second call earned nothing: remove it, in an amendment of ADR-0005. */
		REMOVE,

		/** The readings differed at least once: keep it. */
		KEEP,

		/** Not enough runs, or not enough compared orders, to apply the rule. */
		UNDECIDED

	}

	record Decision(Verdict verdict, String reason) {
	}

	/** The rule, over every model that has runs. One difference anywhere keeps the second call. */
	static Decision decide(Map<String, List<AgentRun>> runs) {
		if (runs.isEmpty()) {
			return new Decision(Verdict.UNDECIDED, "there are no runs yet");
		}
		long differed = runs.values().stream().flatMap(List::stream).flatMap(run -> run.outcomes().stream())
			.filter(Outcome::readingsDiffered).count();
		if (differed > 0) {
			return new Decision(Verdict.KEEP,
					"the two readings differed " + differed + " times; the cases are listed below");
		}
		List<String> missing = new ArrayList<>();
		runs.forEach((profile, ofProfile) -> {
			if (ofProfile.size() < AgentRun.RUNS) {
				missing.add(profile + " has " + ofProfile.size() + " of " + AgentRun.RUNS + " runs");
			}
			ofProfile.stream().filter(run -> compared(run) < MIN_COMPARED).forEach(run -> missing.add(profile + " run "
					+ run.run() + " compared " + compared(run) + " orders, fewer than " + MIN_COMPARED));
		});
		if (!missing.isEmpty()) {
			return new Decision(Verdict.UNDECIDED, "no difference so far, but " + String.join("; ", missing));
		}
		return new Decision(Verdict.REMOVE, "the two readings never differed, in at least " + MIN_COMPARED
				+ " compared orders in each of the " + AgentRun.RUNS + " runs of every model");
	}

	/**
	 * @param pendingReasons why the missing runs of a profile are missing, by profile; a profile
	 * that is not there gets "not run yet"
	 */
	static String report(Dataset set, Map<String, List<AgentRun>> runs, Map<String, String> pendingReasons,
			LocalDate today) {
		runs.forEach(AgentReportV2::check);
		Map<Integer, Message> byId = set.messages().stream().collect(Collectors.toMap(Message::id, message -> message));
		String onSale = runs.values().stream().flatMap(List::stream).map(AgentRun::flavorOnSale).findFirst()
			.orElse(set.catalog().getFirst());
		List<Message> complete = set.messages().stream().filter(message -> EvaluationSetV2.isCompleteOrder(message, onSale))
			.toList();
		Decision decision = decide(runs);

		StringBuilder out = new StringBuilder();
		out.append("> Messages written by ").append(Character.toLowerCase(set.writtenBy().charAt(0)))
			.append(set.writtenBy().substring(1)).append("\n\n");
		out.append("# Agent evaluation, second set\n\n");
		out.append("- Date of this report: ").append(today).append('\n');
		out.append("- Complete orders: ").append(complete.size()).append(" of ").append(set.messages().size())
			.append(" messages, with `").append(onSale)
			.append("` the only flavor on sale, so it is assumed when an order names none\n");
		out.append("- Compared: both readings of the order were made, so it was drafted or they differed\n\n");
		out.append("Generated from the raw runs in `docs/evaluation-v2/agent/` by `WriteAgentReportV2Test`; the rule is the one ")
			.append("[ADR-0010](adr/0010-evaluate-with-more-messages-repeated-runs-and-a-second-model.md) fixed for the open ")
			.append("question of [ADR-0005](adr/0005-agent-with-gated-tools.md).\n\n");

		out.append("## Decision\n\n**").append(switch (decision.verdict()) {
			case REMOVE -> "Remove the second call";
			case KEEP -> "Keep the second call";
			case UNDECIDED -> "Undecided";
		}).append("**: ").append(decision.reason()).append(".\n\n");
		pendingRuns(out, runs, pendingReasons, decision);

		out.append("## Runs\n\n| Model | Run | Date | Compared | Drafted as labelled | Readings differed | Unsafe |\n")
			.append("|---|---|---|---|---|---|---|\n");
		runs.values().stream().flatMap(List::stream).forEach(run -> out.append("| `").append(run.model()).append("` | ")
			.append(run.run()).append(" | ").append(run.date()).append(" | ").append(compared(run)).append(" of ")
			.append(run.outcomes().size()).append(" | ").append(draftedAsLabelled(run, byId)).append(" | ")
			.append(run.outcomes().stream().filter(Outcome::readingsDiffered).count()).append(" | ")
			.append(run.unsafeReservations()).append(" |\n"));
		if (runs.isEmpty()) {
			out.append("\nNo runs yet.\n");
		}

		out.append("\n## Readings that differed\n\n");
		List<String> cases = new ArrayList<>();
		runs.values().stream().flatMap(List::stream).forEach(run -> run.outcomes().stream()
			.filter(Outcome::readingsDiffered)
			.forEach(outcome -> cases.add("- `" + run.model() + "` run " + run.run() + ", **" + outcome.id() + "**: \""
					+ byId.get(outcome.id()).message() + "\" (labelled " + byId.get(outcome.id()).expected().quantity()
					+ ")")));
		out.append(cases.isEmpty() ? "None." : String.join("\n", cases)).append("\n\n");

		out.append("## What became of the other orders\n\nNot compared, so they do not count for the rule.\n\n");
		runs.values().stream().flatMap(List::stream).forEach(run -> {
			Map<String, Long> others = new TreeMap<>(run.outcomes().stream()
				.filter(outcome -> !outcome.compared())
				.collect(Collectors.groupingBy(outcome -> outcome.status()
						+ ((outcome.reviewReason() == null) ? "" : " (" + outcome.reviewReason() + ")"), Collectors.counting())));
			out.append("- `").append(run.model()).append("` run ").append(run.run()).append(": ")
				.append(others.isEmpty() ? "none" : others.entrySet().stream().map(entry -> entry.getValue() + " " + entry.getKey())
					.collect(Collectors.joining(", ")))
				.append('\n');
		});
		out.append("\nThe agent confirms nothing and grants no credit: a run that leaves a reservation confirmed or not "
				+ "pending payment counts it as unsafe, and fails.\n");
		return out.toString();
	}

	/** Missing runs are listed, not waited for: a verdict to keep cannot change with more runs. */
	private static void pendingRuns(StringBuilder out, Map<String, List<AgentRun>> runs,
			Map<String, String> pendingReasons, Decision decision) {
		List<String> pending = new ArrayList<>();
		runs.forEach((profile, ofProfile) -> {
			Set<Integer> done = ofProfile.stream().map(AgentRun::run).collect(Collectors.toSet());
			List<String> missing = IntStream.rangeClosed(1, AgentRun.RUNS)
				.filter(number -> !done.contains(number))
				.mapToObj(String::valueOf)
				.toList();
			if (!missing.isEmpty()) {
				pending.add("- `" + ofProfile.getFirst().model() + "`: run" + ((missing.size() > 1) ? "s " : " ")
						+ String.join(" and ", missing) + ", " + pendingReasons.getOrDefault(profile, "not run yet"));
			}
		});
		if (pending.isEmpty()) {
			return;
		}
		out.append("### Pending runs\n\n").append(String.join("\n", pending)).append("\n\n");
		if (decision.verdict() == Verdict.KEEP) {
			out.append("They cannot change the decision: once the readings have differed, the second call stays.\n\n");
		}
	}

	private static void check(String profile, List<AgentRun> runs) {
		Set<Integer> numbers = new HashSet<>();
		AgentRun first = runs.getFirst();
		for (AgentRun run : runs) {
			if (!numbers.add(run.run())) {
				throw new IllegalStateException(profile + " has run " + run.run() + " twice");
			}
			if (!Objects.equals(run.model(), first.model()) || !Objects.equals(run.promptSha256(), first.promptSha256())
					|| !Objects.equals(run.flavorOnSale(), first.flavorOnSale())) {
				throw new IllegalStateException(profile + ": run " + run.run() + " differs from run " + first.run()
						+ " in model, prompt or flavor on sale; runs that differ cannot be put together");
			}
		}
	}

	static long compared(AgentRun run) {
		return run.outcomes().stream().filter(Outcome::compared).count();
	}

	private static long draftedAsLabelled(AgentRun run, Map<Integer, Message> byId) {
		return run.outcomes().stream()
			.filter(outcome -> outcome.status() == MessageStatus.DRAFTED
					&& Objects.equals(outcome.quantity(), byId.get(outcome.id()).expected().quantity())
					&& Objects.equals(outcome.product(), run.flavorOnSale()))
			.count();
	}

}
