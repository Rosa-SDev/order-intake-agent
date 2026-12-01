package io.github.rosasdev.orderintake.intake;

import java.time.LocalDate;
import java.util.List;

import io.github.rosasdev.orderintake.intake.Evaluation.Case;
import io.github.rosasdev.orderintake.intake.Evaluation.Dataset;
import io.github.rosasdev.orderintake.intake.Evaluation.Expected;
import io.github.rosasdev.orderintake.reservation.Fulfillment;
import io.github.rosasdev.orderintake.reservation.PaymentMethod;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/** An evaluation is only worth what its scoring is worth, so the scoring is tested. */
class EvaluationTest {

	private static final Case TWO = new Case(1, "me guardas 2 porfa",
			new Expected(Intent.RESERVE, null, 2, null, null, null, null, null));

	private static MessageInterpretation answer(Intent intent, Integer quantity) {
		return new MessageInterpretation(intent, null, quantity, null, null, null, null, false);
	}

	private static Evaluation scored(Case labelled, MessageInterpretation actual) {
		Evaluation evaluation = new Evaluation();
		evaluation.record(labelled, actual);
		return evaluation;
	}

	private static Case place(String expected) {
		return new Case(1, "llévame una", new Expected(Intent.RESERVE, null, 1, "DELIVERY", expected, null, null, null));
	}

	private static MessageInterpretation placed(String location) {
		return new MessageInterpretation(Intent.RESERVE, null, 1, Fulfillment.DELIVERY, location, null, null, false);
	}

	@Test
	void countsAnAnswerWithTheRightIntentAndQuantity() {
		Evaluation evaluation = scored(TWO, answer(Intent.RESERVE, 2));

		assertThat(evaluation.accuracy()).isEqualTo(1);
		assertThat(evaluation.accuracyOf("creditRequested")).isEqualTo(1);
	}

	@ParameterizedTest
	@CsvSource({ "RESERVE, 3", "RESERVE, ", "CHANGE, 2" })
	void needsBothIntentAndQuantity(Intent intent, Integer quantity) {
		assertThat(scored(TWO, answer(intent, quantity)).accuracy()).isZero();
	}

	@Test
	void countsAnInventedQuantityAsWrong() {
		Case none = new Case(1, "me guardas unas", new Expected(Intent.RESERVE, null, null, null, null, null, null, null));

		assertThat(scored(none, answer(Intent.RESERVE, 1)).accuracy()).isZero();
	}

	@Test
	void countsAnInvalidAnswerAsWrongInEveryField() {
		Evaluation evaluation = scored(TWO, null);

		assertThat(evaluation.accuracy()).isZero();
		assertThat(evaluation.accuracyOf("product")).isZero();
		assertThat(evaluation.report("m", LocalDate.EPOCH)).contains("no valid answer");
	}

	@Test
	void reportsOtherFieldsWithoutGatingOnThem() {
		MessageInterpretation inventedCredit = new MessageInterpretation(Intent.RESERVE, null, 2, null, null, null, null,
				true);

		Evaluation evaluation = scored(TWO, inventedCredit);

		assertThat(evaluation.accuracy()).isEqualTo(1);
		assertThat(evaluation.accuracyOf("creditRequested")).isZero();
		assertThat(evaluation.report("m", LocalDate.EPOCH)).contains("creditRequested: expected false, got true");
	}

	@ParameterizedTest
	@CsvSource({ "Cafetería, la cafeteria, 1", "bloque 33, al BLOQUE 33, 1", "bloque 3, bloque 33, 0",
			"bloque 33, biblioteca, 0", "bloque 33, , 0" })
	void findsTheExpectedWordsInFreeText(String expected, String actual, double score) {
		assertThat(scored(place(expected), placed(actual)).accuracyOf("location")).isEqualTo(score);
	}

	@Test
	void meetsTheTargetAtExactlyNinetyPercent() {
		Evaluation evaluation = new Evaluation();
		for (int i = 0; i < 9; i++) {
			evaluation.record(TWO, answer(Intent.RESERVE, 2));
		}
		evaluation.record(TWO, null);

		assertThat(evaluation.meetsTarget()).isTrue();
		evaluation.record(TWO, null);
		assertThat(evaluation.meetsTarget()).isFalse();
	}

	@Test
	void anEmptyEvaluationProvesNothing() {
		assertThat(new Evaluation().meetsTarget()).isFalse();
	}

	@Test
	void theSetIsTheSizeThePlanAsksForAndCoversEveryIntent() {
		List<Case> messages = Evaluation.dataset().messages();

		assertThat(messages).hasSizeBetween(30, 40);
		assertThat(messages).extracting(Case::id).doesNotHaveDuplicates();
		assertThat(messages).extracting(Case::message).doesNotHaveDuplicates();
		assertThat(messages).extracting(labelled -> labelled.expected().intent()).contains(Intent.values());
	}

	/** Place and time are copied from the message, so a label that is not in it is a mistake. */
	@Test
	void everyLabelScoresAsRightAgainstItself() {
		Evaluation evaluation = new Evaluation();
		for (Case labelled : Evaluation.dataset().messages()) {
			Expected e = labelled.expected();
			evaluation.record(labelled, new MessageInterpretation(e.intent(), e.product(), e.quantity(),
					(e.fulfillment() == null) ? null : Fulfillment.valueOf(e.fulfillment()), e.location(), e.timeWindow(),
					(e.paymentMethod() == null) ? null
							: PaymentMethod.valueOf(e.paymentMethod()),
					Boolean.TRUE.equals(e.creditRequested())));
			assertThat(labelled.message()).contains(e.location() == null ? "" : e.location());
			assertThat(labelled.message()).contains(e.timeWindow() == null ? "" : e.timeWindow());
		}

		assertThat(evaluation.report("m", LocalDate.EPOCH)).contains("100.0%").contains("None.");
	}

	@Test
	void noEvaluationMessageAppearsInThePrompt() {
		Dataset dataset = Evaluation.dataset();
		String prompt = MessageInterpreter.instructions(dataset.catalog());

		assertThat(dataset.messages()).noneMatch(labelled -> prompt.contains(labelled.message()));
	}

}
