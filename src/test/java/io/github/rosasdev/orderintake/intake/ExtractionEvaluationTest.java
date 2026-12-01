package io.github.rosasdev.orderintake.intake;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;

import io.github.rosasdev.orderintake.TestcontainersConfiguration;
import io.github.rosasdev.orderintake.intake.Evaluation.Case;
import io.github.rosasdev.orderintake.intake.Evaluation.Dataset;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Measures the configured model on the evaluation set and writes
 * {@code docs/evaluation-report.md}. Calls the real provider, so it only runs when asked
 * for with {@code -Deval=true}; see ADR-0004.
 */
@EnabledIfSystemProperty(named = "eval", matches = "true")
@SpringBootTest
@ActiveProfiles("gemini")
@Import(TestcontainersConfiguration.class)
class ExtractionEvaluationTest {

	/** Between messages, to stay under a per-minute quota. Change with -Deval.delayMs. */
	private static final long DELAY_MS = Long.getLong("eval.delayMs", 6500);

	@Autowired
	private MessageInterpreter interpreter;

	@Autowired
	private ChatModel model;

	@Autowired
	private Clock clock;

	@Test
	void reachesTheTargetAccuracy() throws Exception {
		Dataset dataset = Evaluation.dataset();
		Evaluation evaluation = new Evaluation();
		for (Case labelled : dataset.messages()) {
			evaluation.record(labelled, answerTo(labelled, dataset));
			Thread.sleep(DELAY_MS);
		}

		String report = evaluation.report(this.model.getOptions().getModel(), LocalDate.now(this.clock));
		Files.writeString(Path.of("docs", "evaluation-report.md"), report);

		assertThat(evaluation.meetsTarget()).as(report).isTrue();
	}

	/** Only an invalid answer is a result. A failed call ends the run with no report. */
	private MessageInterpretation answerTo(Case labelled, Dataset dataset) {
		try {
			return this.interpreter.interpret(labelled.message(), dataset.catalog());
		}
		catch (MessageNotUnderstoodException ex) {
			return null;
		}
	}

}
