package io.github.rosasdev.orderintake.intake;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;

import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * The raw runs of the second evaluation, one JSON file per run under a folder per profile
 * (ADR-0010). Shared by the extraction and the agent evaluations.
 */
public final class RunFiles {

	private static final JsonMapper JSON = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

	private RunFiles() {
	}

	public static Path pathOf(Path folder, String profile, int run) {
		return folder.resolve(profile).resolve("run-" + run + ".json");
	}

	/**
	 * Writes a run. An existing one is kept unless it is meant to be replaced, because a run spends
	 * quota and cannot be had back.
	 */
	public static void write(Path file, Object run, boolean replace) {
		if (Files.exists(file) && !replace) {
			throw new IllegalStateException(file + " exists; pass -Deval.overwrite=true to replace it");
		}
		try {
			Files.createDirectories(file.getParent());
			Files.writeString(file, JSON.writeValueAsString(run), StandardCharsets.UTF_8);
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	/** Every run under the folder, in the order of their paths. */
	public static <T> List<T> readAll(Path folder, Class<T> type) {
		if (!Files.isDirectory(folder)) {
			return List.of();
		}
		try (Stream<Path> files = Files.walk(folder)) {
			return files.filter(file -> file.getFileName().toString().matches("run-\\d+\\.json"))
				.sorted()
				.map(file -> JSON.readValue(file.toFile(), type))
				.toList();
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	/** Of the interpreter's instructions, so that runs with different prompts are never averaged. */
	public static String promptSha256(List<String> catalog) {
		try {
			byte[] prompt = MessageInterpreter.instructions(catalog).getBytes(StandardCharsets.UTF_8);
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(prompt));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
