package io.github.rosasdev.orderintake.intake;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One run of one model over the second set, as it answered (ADR-0010). Written by its own
 * invocation, so that the three runs of a model can happen on different days, and read back by
 * the report, which needs no model.
 *
 * @param profile the Spring profile that chose the model: {@code gemini} or {@code ollama}
 * @param model the model's id as the provider reports it
 * @param promptSha256 of the interpreter's instructions, so that runs with different prompts are
 * never averaged together
 * @param hardware where a local model ran; null for a hosted one
 * @param answers one per message, in the order of the set
 */
public record ExtractionRun(String set, int run, String profile, String model, LocalDate date, String promptSha256,
		String hardware, List<Answer> answers) {

	/** Where the runs of the second set are kept, one folder per profile. */
	public static final Path FOLDER = Path.of("docs", "evaluation-v2", "extraction");

	static final int RUNS = 3;

	/** @param interpretation what the model understood, or null when its answer was not valid */
	public record Answer(int id, MessageInterpretation interpretation) {
	}

	void write(Path folder, boolean replace) {
		RunFiles.write(RunFiles.pathOf(folder, this.profile, this.run), this, replace);
	}

	/** Every run under the folder, by profile, in the order of their numbers. */
	static Map<String, List<ExtractionRun>> readAll(Path folder) {
		Map<String, List<ExtractionRun>> byProfile = new LinkedHashMap<>();
		RunFiles.readAll(folder, ExtractionRun.class)
			.forEach(run -> byProfile.computeIfAbsent(run.profile(), profile -> new ArrayList<>()).add(run));
		return byProfile;
	}

}
