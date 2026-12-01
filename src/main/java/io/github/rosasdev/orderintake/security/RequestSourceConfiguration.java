package io.github.rosasdev.orderintake.security;

import java.util.List;

import io.modelcontextprotocol.server.transport.DefaultServerTransportSecurityValidator;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Where a request may come from, for {@code /mcp} (ADR-0006) and {@code /api} (ADR-0007). */
@Configuration(proxyBeanMethods = false)
public class RequestSourceConfiguration {

	/**
	 * No origin is allowed because only browsers send one, and no web page is a client of
	 * this application. The host is checked because a page can make its own domain resolve to
	 * this machine.
	 */
	@Bean
	DefaultServerTransportSecurityValidator requestSourceValidator() {
		return DefaultServerTransportSecurityValidator.builder()
				.allowedHosts(List.of("localhost:*", "127.0.0.1:*", "[::1]:*"))
				.build();
	}

}
