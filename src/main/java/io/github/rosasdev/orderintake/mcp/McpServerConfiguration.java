package io.github.rosasdev.orderintake.mcp;

import java.util.List;

import io.modelcontextprotocol.json.jackson3.JacksonMcpJsonMapper;
import io.modelcontextprotocol.server.McpStatelessServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.server.transport.DefaultServerTransportSecurityValidator;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.ai.mcp.server.common.autoconfigure.properties.McpServerStreamableHttpProperties;
import org.springframework.ai.mcp.server.webmvc.transport.WebMvcStatelessServerTransport;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Restricts the MCP server to this machine and to read-only tools (ADR-0006). */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(McpServerStreamableHttpProperties.class)
class McpServerConfiguration {

	/** Replaces the auto-configured transport, which validates no headers. */
	@Bean
	WebMvcStatelessServerTransport webMvcStatelessServerTransport(
			@Qualifier("mcpServerJsonMapper") JsonMapper jsonMapper, McpServerStreamableHttpProperties properties,
			DefaultServerTransportSecurityValidator mcpRequestSourceValidator) {
		return WebMvcStatelessServerTransport.builder()
				.jsonMapper(new JacksonMcpJsonMapper(jsonMapper))
				.messageEndpoint(properties.getMcpEndpoint())
				.securityValidator(mcpRequestSourceValidator)
				.build();
	}

	/**
	 * Refuses to start with a tool not declared as read-only. Spring AI publishes every
	 * {@code ToolCallback} bean over MCP as well, so a tool meant for the agent could
	 * otherwise become public by being made a bean. Its switch against that also turns off
	 * the annotated tools of a stateless server.
	 */
	@Bean
	SmartInitializingSingleton readOnlyToolsGuard(ObjectProvider<List<SyncToolSpecification>> specifications) {
		return () -> specifications.stream()
				.flatMap(List::stream)
				.map(SyncToolSpecification::tool)
				.forEach(McpServerConfiguration::requireReadOnly);
	}

	static void requireReadOnly(Tool tool) {
		if (tool.annotations() == null || !Boolean.TRUE.equals(tool.annotations().readOnlyHint())) {
			throw new IllegalStateException("MCP tool " + tool.name() + " is not declared as read-only");
		}
	}

}
