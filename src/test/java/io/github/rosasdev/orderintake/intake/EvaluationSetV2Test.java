package io.github.rosasdev.orderintake.intake;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

import io.github.rosasdev.orderintake.intake.Evaluation.Expected;
import io.github.rosasdev.orderintake.intake.EvaluationSetV2.Dataset;
import io.github.rosasdev.orderintake.intake.EvaluationSetV2.Message;
import io.github.rosasdev.orderintake.intake.EvaluationSetV2.Situation;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * What makes the second set fit to be scored, checked on made-up sets, and the real set checked
 * in every build (ADR-0010).
 */
class EvaluationSetV2Test {

	private static final List<String> CATALOG = List.of("Vainilla con chips", "Chocolate");

	private static final List<Situation> SITUATIONS = List.of(new Situation(1, Intent.RESERVE, "Pedir galletas"),
			new Situation(2, Intent.PRICE, "Preguntar el precio"));

	private static final String PROMPT = "You interpret messages. Catalog: Vainilla con chips, Chocolate";

	private static final String WRITTEN_BY = "a language model of another family than the evaluated ones";

	private static Expected reserve(int quantity) {
		return new Expected(Intent.RESERVE, "Chocolate", quantity, null, null, null, null, null);
	}

	/** A fit set: 100 made-up messages in three styles, all for the first situation. */
	private static List<Message> fitMessages() {
		List<Message> messages = new ArrayList<>();
		for (int id = 1; id <= 100; id++) {
			messages.add(new Message(id, "C" + (1 + id % 3), 1, false, "mensaje de mentira numero " + id,
					reserve(1 + id % 4)));
		}
		return messages;
	}

	private static List<String> problemsWith(UnaryOperator<List<Message>> change) {
		return EvaluationSetV2.problems(new Dataset(CATALOG, WRITTEN_BY, SITUATIONS, change.apply(fitMessages())),
				List.of("me guardas 2 porfa"), PROMPT);
	}

	private static List<String> problemsWithFirst(Message replacement) {
		return problemsWith(messages -> {
			List<Message> changed = new ArrayList<>(messages);
			changed.set(0, replacement);
			return changed;
		});
	}

	@Test
	void acceptsAFitSet() {
		assertThat(problemsWith(UnaryOperator.identity())).isEmpty();
	}

	@Test
	void readsTheFormatOfTheFile() {
		Dataset read = JsonMapper.shared().readValue("""
				{"catalog": ["Chocolate"],
				 "writtenBy": "a language model of another family than the evaluated ones",
				 "situations": [{"id": 12, "intent": "PICKUP", "description": "Avisar que vas a recoger la tuya"}],
				 "messages": [
				   {"id": 1, "author": "C2", "writerSituation": 12, "ambiguous": true, "message": "ya voy llegando",
				    "expected": {"intent": "LOGISTICS"}}
				 ]}
				""", Dataset.class);

		Message message = read.messages().getFirst();
		assertThat(message.author()).isEqualTo("C2");
		assertThat(message.ambiguous()).isTrue();
		assertThat(read.situationOf(message).intent()).isEqualTo(Intent.PICKUP);
	}

	@Test
	void needsAHundredMessagesInThreeStylesAndSaysWhoWroteThem() {
		assertThat(problemsWith(messages -> messages.subList(0, 99))).anyMatch(line -> line.contains("fewer than 100"));
		assertThat(problemsWith(messages -> messages.stream()
			.map(m -> new Message(m.id(), "C1", m.writerSituation(), false, m.message(), m.expected()))
			.toList())).anyMatch(line -> line.contains("1 styles, fewer than 3"));
		assertThat(EvaluationSetV2.problems(new Dataset(CATALOG, " ", SITUATIONS, fitMessages()), List.of(), PROMPT))
			.anyMatch(line -> line.contains("who wrote it"));
	}

	@Test
	void namesWritersOnlyAsStyles() {
		assertThat(problemsWithFirst(new Message(1, "W1", 1, false, "otro mensaje de mentira", reserve(1))))
			.anyMatch(line -> line.contains("must be a style"));
	}

	@Test
	void needsTheIntentOfTheSituationUnlessTheMessageIsAmbiguous() {
		Expected otherReading = new Expected(Intent.CHANGE, null, null, null, null, null, null, null);

		assertThat(problemsWithFirst(new Message(1, "C2", 1, false, "otro mensaje de mentira", otherReading)))
			.anyMatch(line -> line.contains("must be marked ambiguous"));
		assertThat(problemsWithFirst(new Message(1, "C2", 1, true, "otro mensaje de mentira", otherReading))).isEmpty();
		assertThat(problemsWithFirst(new Message(1, "C2", 1, true, "otro mensaje de mentira", reserve(1)))).isEmpty();
	}

	@Test
	void needsASituationOfTheList() {
		assertThat(problemsWithFirst(new Message(1, "C2", 99, false, "otro mensaje de mentira", reserve(1))))
			.anyMatch(line -> line.contains("situation 99 is not in the list"));
	}

	@Test
	void refusesRepeatedIdsAndTexts() {
		assertThat(problemsWithFirst(new Message(2, "C1", 1, false, "otro texto", reserve(1))))
			.anyMatch(line -> line.contains("id is repeated"));
		assertThat(problemsWithFirst(new Message(1, "C1", 1, false, " Mensaje de mentira, NÚMERO 2! ", reserve(1))))
			.anyMatch(line -> line.equals("message 2: the text repeats message 1"));
	}

	@Test
	void refusesACopyOfTheFirstSetEvenReworded() {
		assertThat(problemsWithFirst(new Message(1, "C1", 1, false, "¡Me guardas 2, porfa!", reserve(2))))
			.anyMatch(line -> line.contains("too similar"));
		assertThat(problemsWithFirst(new Message(1, "C1", 1, false, "porfa me guardas 2", reserve(2))))
			.anyMatch(line -> line.contains("too similar"));
		assertThat(problemsWithFirst(new Message(1, "C1", 1, false, "me guardas 2 de chocolate para el viernes",
				reserve(2)))).noneMatch(line -> line.contains("too similar"));
	}

	@Test
	void refusesAMessageOfThePrompt() {
		assertThat(problemsWithFirst(new Message(1, "C1", 1, false, "You interpret messages", reserve(2))))
			.anyMatch(line -> line.contains("appears in the prompt"));
	}

	@Test
	void refusesLabelsTheScoringCannotRead() {
		Expected badLabel = new Expected(Intent.RESERVE, "chocolate", 0, "DOOR", " ", null, "CARD", null);

		assertThat(problemsWithFirst(new Message(1, "C2", 1, false, "otro mensaje de mentira", badLabel)))
			.anySatisfy(line -> assertThat(line).contains("positive"))
			.anySatisfy(line -> assertThat(line).contains("fulfillment DOOR"))
			.anySatisfy(line -> assertThat(line).contains("paymentMethod CARD"))
			.anySatisfy(line -> assertThat(line).contains("blank instead of left out"))
			.anySatisfy(line -> assertThat(line).contains("exactly as in the catalog"));
	}

	@Test
	void countsAsACompleteOrderAClearReservationWithAQuantityOfTheFlavorOnSaleOrOfNone() {
		Expected noFlavor = new Expected(Intent.RESERVE, null, 2, null, null, null, null, null);
		Expected vanilla = new Expected(Intent.RESERVE, "Vainilla con chips", 1, null, null, null, null, null);
		Expected noQuantity = new Expected(Intent.RESERVE, "Chocolate", null, null, null, null, null, null);

		assertThat(complete(false, reserve(2))).isTrue();
		assertThat(complete(false, noFlavor)).isTrue();
		assertThat(complete(false, vanilla)).isFalse();
		assertThat(complete(false, noQuantity)).isFalse();
		assertThat(complete(true, reserve(2))).isFalse();
	}

	/** With Chocolate the only flavor on sale. */
	private static boolean complete(boolean ambiguous, Expected label) {
		return EvaluationSetV2.isCompleteOrder(new Message(1, "C1", 1, ambiguous, "x", label), "Chocolate");
	}

	@Test
	void hasAtLeastThirtyCompleteOrdersWithTheFirstFlavorOnSale() {
		Dataset set = EvaluationSetV2.require();
		String onSale = set.catalog().getFirst();

		assertThat(set.messages().stream().filter(message -> EvaluationSetV2.isCompleteOrder(message, onSale)))
			.hasSizeGreaterThanOrEqualTo(30);
	}

	@Test
	void readsBlindLabelsAndSkipsTheRowsNotLabelledYet() throws Exception {
		Map<Integer, Expected> labels = EvaluationSetV2.readBlindLabels(new StringReader("""
				﻿id,mensaje,intent,product,quantity,fulfillment,location,timeWindow,paymentMethod,creditRequested
				18,"anotame 3, te pago el lunes",reserve,,3,,,lunes,,true
				23,"necesito 25 \"\"ya\"\"",,,,,,,,
				53,¿Me llevas una al auditorio?,RESERVE,,1,delivery,auditorio,,,
				"""));

		assertThat(labels).containsOnlyKeys(18, 53);
		assertThat(labels.get(18)).isEqualTo(new Expected(Intent.RESERVE, null, 3, null, null, "lunes", null, true));
		assertThat(labels.get(53).fulfillment()).isEqualTo("DELIVERY");
		assertThat(labels.get(53).creditRequested()).isFalse();
	}

	@Test
	void refusesBlindLabelsWithOtherColumns() {
		assertThatIllegalArgumentException()
			.isThrownBy(() -> EvaluationSetV2.readBlindLabels(new StringReader("id,intent\n3,PRICE\n")))
			.withMessageContaining("columns");
	}

	@Test
	void theSetInTheRepositoryIsFit() {
		Dataset set = EvaluationSetV2.require();
		List<String> firstSet = Evaluation.dataset().messages().stream().map(Evaluation.Case::message).toList();

		assertThat(EvaluationSetV2.problems(set, firstSet, MessageInterpreter.instructions(set.catalog()))).isEmpty();
	}

	/** Absent or not labelled yet, they are left out; once there, they are about messages of the set. */
	@Test
	void theBlindLabelsInTheRepositoryAreAboutMessagesOfTheSet() {
		Map<Integer, Expected> labels = EvaluationSetV2.blindLabels();
		List<Integer> ids = EvaluationSetV2.require().messages().stream().map(Message::id).toList();

		assertThat(ids).containsAll(labels.keySet());
	}

}
