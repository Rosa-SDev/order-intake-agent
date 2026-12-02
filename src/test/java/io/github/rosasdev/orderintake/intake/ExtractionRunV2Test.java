package io.github.rosasdev.orderintake.intake;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import io.github.rosasdev.orderintake.EvaluationSettings;
import io.github.rosasdev.orderintake.TestcontainersConfiguration;
import io.github.rosasdev.orderintake.intake.EvaluationSetV2.Dataset;
import io.github.rosasdev.orderintake.intake.EvaluationSetV2.Message;
import io.github.rosasdev.orderintake.intake.ExtractionRun.Answer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * One run of one model over the second set (ADR-0010). Calls the real model, so it runs only
 * when asked for, and writes the answers as they came to
 * {@code docs/evaluation-v2/extraction/<profile>/run-<n>.json}. It scores nothing: the report is
 * written afterwards from all the runs, by {@code WriteExtractionReportV2Test}.
 *
 * <pre>
 * ./mvnw test -Dtest=ExtractionRunV2Test -Deval=true -Deval.set=v2 -Deval.run=1 -Deval.profile=gemini
 * </pre>
 *
 * See {@link EvaluationSettings} for the other options.
 */
@EnabledIfSystemProperty(named = "eval", matches = "true")
@EnabledIfSystemProperty(named = "eval.set", matches = "v2")
@SpringBootTest
@ActiveProfiles(resolver = EvaluationSettings.Profile.class)
@Import(TestcontainersConfiguration.class)
class ExtractionRunV2Test {

	@Autowired
	private MessageInterpreter interpreter;

	@Autowired
	private ChatModel model;

	@Autowired
	private Clock clock;

	@Test
	void answersEveryMessageOfTheSecondSet() throws Exception {
		int run = EvaluationSettings.run();
		String hardware = EvaluationSettings.hardware();
		long delayMs = EvaluationSettings.delayMs(6500);
		Dataset set = EvaluationSetV2.require();

		List<Answer> answers = new ArrayList<>();
		for (Message message : set.messages()) {
			answers.add(new Answer(message.id(), answerTo(message, set)));
			Thread.sleep(delayMs);
		}

		new ExtractionRun("v2", run, EvaluationSettings.profile(), this.model.getOptions().getModel(),
				LocalDate.now(this.clock), ExtractionRun.sha256(MessageInterpreter.instructions(set.catalog())), hardware,
				answers)
			.write(ExtractionRun.FOLDER, EvaluationSettings.overwrite());
	}

	/** Only an invalid answer is a result. A failed call ends the run with nothing written. */
	private MessageInterpretation answerTo(Message message, Dataset set) {
		try {
			return this.interpreter.interpret(message.message(), set.catalog());
		}
		catch (MessageNotUnderstoodException ex) {
			return null;
		}
	}

}
