package com.chebh.billing.shared.security;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

public class CorrelationIdFilter extends OncePerRequestFilter {

	private static final String HEADER_NAME = "X-Request-ID";
	private static final String MDC_KEY = "correlationId";
	private static final Pattern VALID_ID = Pattern.compile("[A-Za-z0-9._-]{1,128}");

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
			FilterChain filterChain) throws ServletException, IOException {
		String requestedId = request.getHeader(HEADER_NAME);
		String correlationId = requestedId != null && VALID_ID.matcher(requestedId).matches()
				? requestedId
				: UUID.randomUUID().toString();
		response.setHeader(HEADER_NAME, correlationId);
		String previousId = MDC.get(MDC_KEY);
		MDC.put(MDC_KEY, correlationId);
		try {
			filterChain.doFilter(request, response);
		} finally {
			if (previousId == null) {
				MDC.remove(MDC_KEY);
			} else {
				MDC.put(MDC_KEY, previousId);
			}
		}
	}
}
