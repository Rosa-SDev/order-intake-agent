package io.github.rosasdev.orderintake.security;

import java.util.Collections;
import java.util.List;

import io.modelcontextprotocol.server.transport.DefaultServerTransportSecurityValidator;
import io.modelcontextprotocol.server.transport.HeaderAccessor;
import io.modelcontextprotocol.server.transport.ServerTransportSecurityException;
import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpHeaders;

/**
 * Where a request to {@code /api} may come from: this machine, and either no web page or a page
 * of this same application (ADR-0007, amended by ADR-0008).
 *
 * <p>The host is checked first, so a page that makes its own domain resolve to this machine is
 * refused even though its origin then matches the {@code Host} it sends. The origin is compared
 * as a whole, never as a pattern, so no other port or scheme of {@code localhost} matches.
 */
final class SameOriginRequestSource {

	private final DefaultServerTransportSecurityValidator localHost;

	SameOriginRequestSource(List<String> allowedHosts) {
		this.localHost = DefaultServerTransportSecurityValidator.builder().allowedHosts(allowedHosts).build();
	}

	void check(HttpServletRequest request) throws ServerTransportSecurityException {
		this.localHost.validate(new HeadersWithoutOrigin(request));
		String origin = request.getHeader(HttpHeaders.ORIGIN);
		if (origin == null || origin.isBlank()) {
			return;
		}
		String own = request.getScheme() + "://" + request.getHeader(HttpHeaders.HOST);
		if (!origin.equalsIgnoreCase(own)) {
			throw new ServerTransportSecurityException(403, "Invalid Origin header");
		}
	}

	/** The validator of the SDK refuses every origin; here it only judges the host. */
	private record HeadersWithoutOrigin(HttpServletRequest request) implements HeaderAccessor {

		@Override
		public List<String> getHeader(String name) {
			return HttpHeaders.ORIGIN.equalsIgnoreCase(name) ? List.of()
					: Collections.list(this.request.getHeaders(name));
		}

		@Override
		public List<String> getHeaderNames() {
			return Collections.list(this.request.getHeaderNames())
					.stream()
					.filter(name -> !HttpHeaders.ORIGIN.equalsIgnoreCase(name))
					.toList();
		}

	}

}
