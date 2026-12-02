package io.github.rosasdev.orderintake.intake;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;

import io.github.rosasdev.orderintake.shared.ClockConfiguration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Writes {@code docs/evaluation-report-v2.md} from the runs already in
 * {@code docs/evaluation-v2/extraction/} and the blind labels, if any. Calls no model and needs no
 * database, so it can be run as often as wanted:
 *
 * <pre>
 * ./mvnw test -Dtest=WriteExtractionReportV2Test -Deval.report=v2
 * </pre>
 */
@EnabledIfSystemProperty(named = "eval.report", matches = "v2")
class WriteExtractionReportV2Test {

	@Test
	void writesTheReport() throws Exception {
		String report = ExtractionReportV2.report(EvaluationSetV2.require(), ExtractionRun.readAll(ExtractionRun.FOLDER),
				EvaluationSetV2.blindLabels(), LocalDate.now(ZoneId.of(ClockConfiguration.BUSINESS_ZONE.getId())));
		Files.writeString(Path.of("docs", "evaluation-report-v2.md"), report);
	}

}
