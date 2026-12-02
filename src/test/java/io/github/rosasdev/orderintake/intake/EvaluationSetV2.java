package io.github.rosasdev.orderintake.intake;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import io.github.rosasdev.orderintake.intake.Evaluation.Expected;
import io.github.rosasdev.orderintake.message.InboundMessage;
import io.github.rosasdev.orderintake.reservation.Fulfillment;
import io.github.rosasdev.orderintake.reservation.PaymentMethod;

import tools.jackson.databind.json.JsonMapper;

/**
 * The second evaluation set, written by a language model of another family than the evaluated
 * ones and labelled before any run (ADR-0010). How each field is labelled is
 * {@code docs/eval-labelling-guide.md}.
 *
 * <p>Holds no call to a model. What a fit set is, is checked here and tested on made-up sets, and
 * the real set is checked in every build.
 */
public final class EvaluationSetV2 {

	static final String RESOURCE = "/eval/messages-v2.json";

	static final String BLIND_LABELS = "/eval/blind-labels-v2.csv";

	static final int MIN_MESSAGES = 100;

	static final int MIN_STYLES = 3;

	/** Above this share of shared words, a message is a copy of one of the first set. */
	static final double MAX_SIMILARITY = 0.8;

	private static final Pattern STYLE = Pattern.compile("C[1-9][0-9]*");

	private static final List<String> BLIND_COLUMNS = List.of("id", "mensaje", "intent", "product", "quantity",
			"fulfillment", "location", "timeWindow", "paymentMethod", "creditRequested");

	private EvaluationSetV2() {
	}

	/** The set in the repository, or empty until it is written. */
	public static Optional<Dataset> load() {
		try (InputStream json = EvaluationSetV2.class.getResourceAsStream(RESOURCE)) {
			return (json == null) ? Optional.empty() : Optional.of(JsonMapper.shared().readValue(json, Dataset.class));
		}
		catch (IOException ex) {
			throw new IllegalStateException("cannot read the second evaluation set", ex);
		}
	}

	/** The set in the repository, which a run cannot do without. */
	public static Dataset require() {
		return load().orElseThrow(() -> new IllegalStateException(RESOURCE + " does not exist"));
	}

	/**
	 * The blind labels of the project's author, by message id. Empty while the file is absent or
	 * has no labelled row, so the report leaves the agreement out instead of reporting zero.
	 */
	public static Map<Integer, Expected> blindLabels() {
		try (InputStream csv = EvaluationSetV2.class.getResourceAsStream(BLIND_LABELS)) {
			return (csv == null) ? Map.of()
					: readBlindLabels(new InputStreamReader(csv, StandardCharsets.UTF_8));
		}
		catch (IOException ex) {
			throw new IllegalStateException("cannot read the blind labels", ex);
		}
	}

	/**
	 * Reads rows of {@code id, mensaje} and the eight fields. A row whose intent is empty is not
	 * labelled yet and is left out. Empty cells are absent values; {@code creditRequested} is
	 * true only when it says so.
	 */
	static Map<Integer, Expected> readBlindLabels(Reader source) throws IOException {
		BufferedReader lines = new BufferedReader(source);
		String header = lines.readLine();
		if (header == null) {
			return Map.of();
		}
		List<String> columns = csvCells(header.replace("﻿", ""));
		if (!columns.equals(BLIND_COLUMNS)) {
			throw new IllegalArgumentException("the blind labels must have the columns " + BLIND_COLUMNS
					+ ", but have " + columns);
		}
		Map<Integer, Expected> labels = new LinkedHashMap<>();
		String line;
		while ((line = lines.readLine()) != null) {
			if (line.isBlank()) {
				continue;
			}
			List<String> cells = csvCells(line);
			if (cells.size() != BLIND_COLUMNS.size()) {
				throw new IllegalArgumentException("a blind label row has " + cells.size() + " cells: " + line);
			}
			String intent = cell(cells, 2);
			if (intent == null) {
				continue;
			}
			String quantity = cell(cells, 4);
			labels.put(Integer.valueOf(cells.get(0).strip()),
					new Expected(Intent.valueOf(intent.toUpperCase(Locale.ROOT)), cell(cells, 3),
							(quantity == null) ? null : Integer.valueOf(quantity), upper(cell(cells, 5)), cell(cells, 6),
							cell(cells, 7), upper(cell(cells, 8)), "true".equalsIgnoreCase(cell(cells, 9))));
		}
		return labels;
	}

	private static String cell(List<String> cells, int index) {
		String value = cells.get(index).strip();
		return value.isEmpty() ? null : value;
	}

	private static String upper(String value) {
		return (value == null) ? null : value.toUpperCase(Locale.ROOT);
	}

	/** One line of CSV, with double quotes around cells that hold commas or quotes. */
	static List<String> csvCells(String line) {
		List<String> cells = new ArrayList<>();
		StringBuilder cell = new StringBuilder();
		boolean quoted = false;
		for (int i = 0; i < line.length(); i++) {
			char c = line.charAt(i);
			if (quoted && c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
				cell.append('"');
				i++;
			}
			else if (c == '"') {
				quoted = !quoted;
			}
			else if (c == ',' && !quoted) {
				cells.add(cell.toString());
				cell.setLength(0);
			}
			else {
				cell.append(c);
			}
		}
		cells.add(cell.toString());
		return cells;
	}

	/**
	 * Everything that makes a set unfit to be scored, one line each; empty when it is fit.
	 *
	 * @param firstSet the messages of the first set, which this one must not copy
	 * @param prompt the interpreter's instructions, which must not contain a message
	 */
	static List<String> problems(Dataset set, Collection<String> firstSet, String prompt) {
		List<String> problems = new ArrayList<>();
		if (set.writtenBy() == null || set.writtenBy().isBlank()) {
			problems.add("the set does not say who wrote it");
		}
		if (set.catalog() == null || set.catalog().isEmpty()) {
			problems.add("the catalog is empty");
		}
		Map<Integer, Situation> situations = new HashMap<>();
		for (Situation situation : (set.situations() == null) ? List.<Situation>of() : set.situations()) {
			if (situation.intent() == null || situation.description() == null || situation.description().isBlank()) {
				problems.add("situation " + situation.id() + " needs an intent and a description");
			}
			if (situations.put(situation.id(), situation) != null) {
				problems.add("situation " + situation.id() + " is repeated");
			}
		}
		if (situations.isEmpty()) {
			problems.add("the set lists no situations");
		}
		List<Message> messages = (set.messages() == null) ? List.of() : set.messages();
		if (messages.size() < MIN_MESSAGES) {
			problems.add("the set has " + messages.size() + " messages, fewer than " + MIN_MESSAGES);
		}
		Set<String> styles = new HashSet<>();
		Set<Integer> ids = new HashSet<>();
		Map<String, Integer> texts = new HashMap<>();
		List<Set<String>> earlier = firstSet.stream().map(EvaluationSetV2::words).toList();
		for (Message message : messages) {
			String at = "message " + message.id() + ": ";
			if (!ids.add(message.id())) {
				problems.add(at + "the id is repeated");
			}
			if (message.author() == null || !STYLE.matcher(message.author()).matches()) {
				problems.add(at + "the author must be a style C1, C2, …, but is " + message.author());
			}
			else {
				styles.add(message.author());
			}
			if (message.message() == null || message.message().isBlank()) {
				problems.add(at + "the text is blank");
				continue;
			}
			if (message.message().length() > InboundMessage.MAX_LENGTH) {
				problems.add(at + "the text is longer than " + InboundMessage.MAX_LENGTH + " characters");
			}
			Integer twin = texts.putIfAbsent(String.join(" ", normalize(message.message())), message.id());
			if (twin != null) {
				problems.add(at + "the text repeats message " + twin);
			}
			Set<String> mine = words(message.message());
			if (earlier.stream().anyMatch(theirs -> similarity(mine, theirs) >= MAX_SIMILARITY)) {
				problems.add(at + "the text is too similar to a message of the first set");
			}
			if (prompt.contains(message.message().strip())) {
				problems.add(at + "the text appears in the prompt");
			}
			Situation situation = situations.get(message.writerSituation());
			if (situation == null) {
				problems.add(at + "situation " + message.writerSituation() + " is not in the list");
			}
			if (message.expected() == null || message.expected().intent() == null) {
				problems.add(at + "the labelled intent is missing");
				continue;
			}
			if (situation != null && !message.ambiguous() && situation.intent() != message.expected().intent()) {
				problems.add(at + "the labelled intent " + message.expected().intent() + " is not the one of situation "
						+ situation.id() + " (" + situation.intent() + "), so the message must be marked ambiguous");
			}
			labelProblems(at, message.expected(), set.catalog(), problems);
		}
		if (styles.size() < MIN_STYLES) {
			problems.add("the set has " + styles.size() + " styles, fewer than " + MIN_STYLES);
		}
		return problems;
	}

	/** Labels that the scoring could not read, or that break the guide. */
	static void labelProblems(String at, Expected label, List<String> catalog, List<String> problems) {
		if (label.quantity() != null && label.quantity() <= 0) {
			problems.add(at + "the quantity must be positive");
		}
		if (label.fulfillment() != null && !isNameOf(label.fulfillment(), Fulfillment.values())) {
			problems.add(at + "fulfillment " + label.fulfillment() + " is not one of "
					+ Arrays.toString(Fulfillment.values()));
		}
		if (label.paymentMethod() != null && !isNameOf(label.paymentMethod(), PaymentMethod.values())) {
			problems.add(at + "paymentMethod " + label.paymentMethod() + " is not one of "
					+ Arrays.toString(PaymentMethod.values()));
		}
		for (String text : new String[] { label.product(), label.location(), label.timeWindow() }) {
			if (text != null && text.isBlank()) {
				problems.add(at + "a text field is blank instead of left out");
			}
		}
		if (label.product() != null && catalog != null && !catalog.contains(label.product())
				&& catalog.stream().anyMatch(flavor -> flavor.equalsIgnoreCase(label.product().strip()))) {
			problems.add(at + "product " + label.product() + " must be written exactly as in the catalog");
		}
	}

	private static boolean isNameOf(String value, Enum<?>[] values) {
		return Arrays.stream(values).anyMatch(known -> known.name().equals(value));
	}

	/**
	 * Whether a message is an order the agent can draft as labelled, when one flavor is on sale: an
	 * unambiguous reservation with a quantity, naming that flavor or none, since the only flavor on
	 * sale is assumed when none is named. These are the orders ADR-0010 counts.
	 */
	public static boolean isCompleteOrder(Message message, String flavorOnSale) {
		Expected expected = message.expected();
		return !message.ambiguous() && expected.intent() == Intent.RESERVE && expected.quantity() != null
				&& (expected.product() == null || expected.product().equals(flavorOnSale));
	}

	/** Shared words over all words: 1 for the same words in any order, 0 for none in common. */
	static double similarity(Set<String> one, Set<String> other) {
		if (one.isEmpty() && other.isEmpty()) {
			return 1;
		}
		Set<String> shared = new HashSet<>(one);
		shared.retainAll(other);
		Set<String> all = new HashSet<>(one);
		all.addAll(other);
		return (double) shared.size() / all.size();
	}

	private static Set<String> words(String text) {
		return new HashSet<>(normalize(text));
	}

	/** Without case, accents or punctuation, so that only the words are compared. */
	private static List<String> normalize(String text) {
		String plain = Normalizer.normalize(text, Normalizer.Form.NFD)
			.replaceAll("\\p{M}", "")
			.toLowerCase(Locale.ROOT)
			.replaceAll("[^a-z0-9]+", " ")
			.strip();
		return plain.isEmpty() ? List.of() : List.of(plain.split(" "));
	}

	/**
	 * @param writtenBy who wrote the messages, which the reports repeat in their first line
	 * @param situations what each message was written for, with the intent it stands for
	 */
	public record Dataset(List<String> catalog, String writtenBy, List<Situation> situations,
			List<Message> messages) {

		public Situation situationOf(Message message) {
			return this.situations.stream()
				.filter(situation -> situation.id() == message.writerSituation())
				.findFirst()
				.orElseThrow();
		}

	}

	public record Situation(int id, Intent intent, String description) {
	}

	/**
	 * @param author the writing style, as {@code C1}, {@code C2}, …
	 * @param writerSituation the id of the situation the message was written for
	 * @param ambiguous whether its label is open to argument; then it is reported apart
	 * @param expected the labels
	 */
	public record Message(int id, String author, int writerSituation, boolean ambiguous, String message,
			Expected expected) {

		/** The same message in the shape the scoring of ADR-0004 takes. */
		public Evaluation.Case asCase() {
			return new Evaluation.Case(this.id, this.message, this.expected);
		}

	}

}
