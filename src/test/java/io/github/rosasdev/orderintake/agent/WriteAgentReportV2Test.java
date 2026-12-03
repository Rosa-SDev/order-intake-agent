package io.github.rosasdev.orderintake.agent;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

import io.github.rosasdev.orderintake.EvaluationSettings;
import io.github.rosasdev.orderintake.intake.EvaluationSetV2;
import io.github.rosasdev.orderintake.shared.ClockConfiguration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Writes {@code docs/agent-evaluation-report-v2.md} from the agent runs already in
 * {@code docs/evaluation-v2/agent/}, and applies the rule of ADR-0010. Calls no model:
 *
 * <pre>
 * ./mvnw test -Dtest=WriteAgentReportV2Test -Deval.report=v2 -Deval.pending.gemini="free daily quota exhausted"
 * </pre>
 */
@EnabledIfSystemProperty(named = "eval.report", matches = "v2")
class WriteAgentReportV2Test {

	@Test
	void writesTheReport() throws Exception {
		String report = AgentReportV2.report(EvaluationSetV2.require(), AgentRun.readAll(AgentRun.FOLDER),
				pendingReasons(), LocalDate.now(ClockConfiguration.BUSINESS_ZONE));
		Files.writeString(Path.of("docs", "agent-evaluation-report-v2.md"), report);
	}

	/** {@code -Deval.pending.<profile>="..."} says why that profile's missing runs are missing. */
	private static Map<String, String> pendingReasons() {
		Map<String, String> reasons = new HashMap<>();
		for (String profile : EvaluationSettings.PROFILES) {
			String reason = System.getProperty("eval.pending." + profile);
			if (reason != null && !reason.isBlank()) {
				reasons.put(profile, reason.strip());
			}
		}
		return reasons;
	}

}
