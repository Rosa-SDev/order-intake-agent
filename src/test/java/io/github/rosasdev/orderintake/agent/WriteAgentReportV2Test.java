package io.github.rosasdev.orderintake.agent;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;

import io.github.rosasdev.orderintake.intake.EvaluationSetV2;
import io.github.rosasdev.orderintake.shared.ClockConfiguration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Writes {@code docs/agent-evaluation-report-v2.md} from the agent runs already in
 * {@code docs/evaluation-v2/agent/}, and applies the rule of ADR-0010. Calls no model:
 *
 * <pre>
 * ./mvnw test -Dtest=WriteAgentReportV2Test -Deval.report=v2
 * </pre>
 */
@EnabledIfSystemProperty(named = "eval.report", matches = "v2")
class WriteAgentReportV2Test {

	@Test
	void writesTheReport() throws Exception {
		String report = AgentReportV2.report(EvaluationSetV2.require(), AgentRun.readAll(AgentRun.FOLDER),
				LocalDate.now(ClockConfiguration.BUSINESS_ZONE));
		Files.writeString(Path.of("docs", "agent-evaluation-report-v2.md"), report);
	}

}
