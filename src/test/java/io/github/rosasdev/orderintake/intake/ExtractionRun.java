package io.github.rosasdev.orderintake.intake;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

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

	private static final JsonMapper JSON = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

	/** @param interpretation what the model understood, or null when its answer was not valid */
	public record Answer(int id, MessageInterpretation interpretation) {
	}

	static Path pathOf(Path folder, String profile, int run) {
		return folder.resolve(profile).resolve("run-" + run + ".json");
	}

	/**
	 * Writes the run. An existing run is kept unless it is meant to be replaced, because a run spends
	 * quota and cannot be had back.
	 */
	void write(Path folder, boolean replace) {
		Path file = pathOf(folder, this.profile, this.run);
		if (Files.exists(file) && !replace) {
			throw new IllegalStateException(file + " exists; pass -Deval.overwrite=true to replace it");
		}
		try {
			Files.createDirectories(file.getParent());
			Files.writeString(file, JSON.writeValueAsString(this), StandardCharsets.UTF_8);
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	/** Every run under the folder, by profile, in the order of their numbers. */
	static Map<String, List<ExtractionRun>> readAll(Path folder) {
		Map<String, List<ExtractionRun>> byProfile = new LinkedHashMap<>();
		if (!Files.isDirectory(folder)) {
			return byProfile;
		}
		try (Stream<Path> files = Files.walk(folder)) {
			files.filter(file -> file.getFileName().toString().matches("run-\\d+\\.json"))
				.sorted()
				.map(file -> JSON.readValue(file.toFile(), ExtractionRun.class))
				.forEach(run -> byProfile.computeIfAbsent(run.profile(), profile -> new ArrayList<>()).add(run));
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
		return byProfile;
	}

	static String sha256(String text) {
		try {
			return HexFormat.of()
				.formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
