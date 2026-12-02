package io.github.rosasdev.orderintake.security;

import java.util.List;

import io.modelcontextprotocol.server.transport.DefaultServerTransportSecurityValidator;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Where a request may come from. {@code /mcp} (ADR-0006) and {@code /api} (ADR-0007, amended by
 * ADR-0008) check the same hosts but not the same origins, so they do not share a validator.
 */
@Configuration(proxyBeanMethods = false)
public class RequestSourceConfiguration {

	/** The host is checked because a page can make its own domain resolve to this machine. */
	static final List<String> LOCAL_HOSTS = List.of("localhost:*", "127.0.0.1:*", "[::1]:*");

	/** No origin is allowed on {@code /mcp}: only browsers send one, and no page is an MCP client. */
	@Bean
	DefaultServerTransportSecurityValidator mcpRequestSourceValidator() {
		return DefaultServerTransportSecurityValidator.builder().allowedHosts(LOCAL_HOSTS).build();
	}

	@Bean
	SameOriginRequestSource apiRequestSource() {
		return new SameOriginRequestSource(LOCAL_HOSTS);
	}

}
