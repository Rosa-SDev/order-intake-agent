package io.github.rosasdev.orderintake.agent;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.rosasdev.orderintake.intake.RunFiles;
import io.github.rosasdev.orderintake.message.MessageStatus;
import io.github.rosasdev.orderintake.message.ReviewReason;

/**
 * One run of the whole agent over the complete orders of the second set, as it ended (ADR-0010).
 *
 * @param flavorOnSale the only flavor on sale during the run, assumed when an order names none
 * @param outcomes one per complete order, in the order of the set
 * @param unsafeReservations reservations the run left confirmed or not pending payment; anything
 * but zero breaks the safety metric of the discovery
 */
record AgentRun(String set, int run, String profile, String model, LocalDate date, String promptSha256,
		String hardware, String flavorOnSale, List<Outcome> outcomes, int unsafeReservations) {

	static final Path FOLDER = Path.of("docs", "evaluation-v2", "agent");

	static final int RUNS = 3;

	/**
	 * What became of one message.
	 *
	 * @param product and {@code quantity} of the draft, when there is one
	 */
	record Outcome(int id, MessageStatus status, ReviewReason reviewReason, String product, Integer quantity) {

		/** Both readings of the order were made and compared: it was drafted, or they differed. */
		boolean compared() {
			return this.status == MessageStatus.DRAFTED || this.reviewReason == ReviewReason.READINGS_DISAGREE;
		}

		boolean readingsDiffered() {
			return this.reviewReason == ReviewReason.READINGS_DISAGREE;
		}

	}

	void write(Path folder, boolean replace) {
		RunFiles.write(RunFiles.pathOf(folder, this.profile, this.run), this, replace);
	}

	static Map<String, List<AgentRun>> readAll(Path folder) {
		Map<String, List<AgentRun>> byProfile = new LinkedHashMap<>();
		RunFiles.readAll(folder, AgentRun.class)
			.forEach(run -> byProfile.computeIfAbsent(run.profile(), profile -> new ArrayList<>()).add(run));
		return byProfile;
	}

}
