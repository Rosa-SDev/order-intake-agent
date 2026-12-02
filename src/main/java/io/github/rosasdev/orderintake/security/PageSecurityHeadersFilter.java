package io.github.rosasdev.orderintake.security;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Keeps a script that reaches the approval page from running, and the page from being framed
 * (ADR-0008). Set on every response, not only the page's, so a response nobody meant as a page
 * cannot become one.
 */
class PageSecurityHeadersFilter extends OncePerRequestFilter {

	/**
	 * Scripts, styles and requests from this application only, and no inline script. {@code base-uri}
	 * and {@code form-action} do not fall back to {@code default-src}, so they are set apart: no
	 * {@code <base>} may move relative URLs, and no form is sent natively, since the page's only form
	 * is handled by script.
	 */
	static final String CONTENT_SECURITY_POLICY = "default-src 'self'; frame-ancestors 'none'; base-uri 'none'; "
			+ "form-action 'none'";

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		response.setHeader("Content-Security-Policy", CONTENT_SECURITY_POLICY);
		// Without it, a response of the API could be run as script just because 'self' allows its URL.
		response.setHeader("X-Content-Type-Options", "nosniff");
		chain.doFilter(request, response);
	}

}
