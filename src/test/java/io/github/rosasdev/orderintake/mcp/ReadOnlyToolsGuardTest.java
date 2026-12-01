package io.github.rosasdev.orderintake.mcp;

import java.util.Map;

import io.github.rosasdev.orderintake.security.RequestSourceConfiguration;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import io.modelcontextprotocol.spec.McpSchema.ToolAnnotations;

import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.function.FunctionToolCallback;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNoException;

class ReadOnlyToolsGuardTest {

	private static void check(ToolAnnotations annotations) {
		McpServerConfiguration.requireReadOnly(
				Tool.builder("a_tool", Map.<String, Object>of("type", "object")).annotations(annotations).build());
	}

	@Test
	void acceptsAToolDeclaredReadOnly() {
		assertThatNoException().isThrownBy(() -> check(ToolAnnotations.builder().readOnlyHint(true).build()));
	}

	@Test
	void refusesAToolThatMayWrite() {
		assertThatExceptionOfType(IllegalStateException.class)
				.isThrownBy(() -> check(ToolAnnotations.builder().readOnlyHint(false).build()))
				.withMessageContaining("a_tool");
	}

	@Test
	void refusesAToolThatDeclaresNothing() {
		assertThatExceptionOfType(IllegalStateException.class).isThrownBy(() -> check(null));
	}

	/** The way a tool of the agent would leak: by being made a bean. */
	@Test
	void doesNotStartWithAnAgentToolAsABean() {
		SpringApplicationBuilder application = new SpringApplicationBuilder(WithAnAgentTool.class).properties(
				"server.port=0", "spring.docker.compose.enabled=false",
				"spring.autoconfigure.exclude="
						+ "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,"
						+ "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration");

		assertThatExceptionOfType(IllegalStateException.class).isThrownBy(application::run)
				.withMessageContaining("create_draft");
	}

	/** Not a component, so that no scan of the test classes picks it up. */
	@EnableAutoConfiguration
	@Import({ McpServerConfiguration.class, RequestSourceConfiguration.class })
	static class WithAnAgentTool {

		@Bean
		ToolCallback agentTool() {
			return FunctionToolCallback.builder("create_draft", (Map<String, Object> input) -> "done")
					.description("writes")
					.inputType(Map.class)
					.build();
		}

	}

}
