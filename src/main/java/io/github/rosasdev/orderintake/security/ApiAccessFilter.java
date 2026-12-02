package io.github.rosasdev.orderintake.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import io.modelcontextprotocol.server.transport.ServerTransportSecurityException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Lets a request reach the REST API only if it comes from this machine, from no web page other
 * than one of this application, and carries the API key (ADR-0007, amended by ADR-0008).
 */
class ApiAccessFilter extends OncePerRequestFilter {

	static final String API_KEY_HEADER = "X-API-Key";

	static final int MIN_KEY_LENGTH = 32;

	private final byte[] apiKey;

	private final SameOriginRequestSource source;

	ApiAccessFilter(String apiKey, SameOriginRequestSource source) {
		if (!StringUtils.hasText(apiKey) || apiKey.length() < MIN_KEY_LENGTH) {
			throw new IllegalStateException(
					"ORDER_INTAKE_API_KEY must be set to a key of at least " + MIN_KEY_LENGTH + " characters");
		}
		this.apiKey = apiKey.getBytes(StandardCharsets.UTF_8);
		this.source = source;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		try {
			this.source.check(request);
		}
		catch (ServerTransportSecurityException ex) {
			refuse(response, ex.getStatusCode(), "Request not allowed from here", ex.getMessage());
			return;
		}
		if (!hasTheKey(request)) {
			response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "ApiKey");
			refuse(response, HttpServletResponse.SC_UNAUTHORIZED, "API key required",
					"the " + API_KEY_HEADER + " header is missing or wrong");
			return;
		}
		chain.doFilter(request, response);
	}

	/** In constant time, so that how long a refusal takes says nothing about the key. */
	private boolean hasTheKey(HttpServletRequest request) {
		String key = request.getHeader(API_KEY_HEADER);
		return key != null && MessageDigest.isEqual(this.apiKey, key.getBytes(StandardCharsets.UTF_8));
	}

	/** The shape of every other error of the API. The texts are constants, so nothing needs escaping. */
	private static void refuse(HttpServletResponse response, int status, String title, String detail)
			throws IOException {
		response.setStatus(status);
		response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
		response.setCharacterEncoding(StandardCharsets.UTF_8);
		response.getWriter()
				.write("{\"title\":\"%s\",\"status\":%d,\"detail\":\"%s\"}".formatted(title, status, detail));
	}

}
