package com.chebh.billing.shared.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.util.regex.Pattern;

class CorrelationIdFilterTest {

	private final CorrelationIdFilter filter = new CorrelationIdFilter();
	private final HttpServletRequest request = mock(HttpServletRequest.class);
	private final HttpServletResponse response = mock(HttpServletResponse.class);
	private final FilterChain chain = mock(FilterChain.class);

	@AfterEach
	void clearMdc() {
		MDC.remove("correlationId");
	}

	@Test
	void usesSafeClientIdAndExposesItToRequestLogs() throws Exception {
		MDC.put("correlationId", "outer-request");
		when(request.getHeader("X-Request-ID")).thenReturn("client-request_123");
		doAnswer(invocation -> {
			assertEquals("client-request_123", MDC.get("correlationId"));
			return null;
		}).when(chain).doFilter(any(), any());

		filter.doFilter(request, response, chain);

		verify(response).setHeader("X-Request-ID", "client-request_123");
		assertEquals("outer-request", MDC.get("correlationId"));
	}

	@Test
	void replacesInvalidClientIdWithGeneratedUuid() throws Exception {
		when(request.getHeader("X-Request-ID")).thenReturn("invalid\r\nheader");
		doAnswer(invocation -> {
			assertTrue(Pattern.matches("[0-9a-f-]{36}", MDC.get("correlationId")));
			return null;
		}).when(chain).doFilter(any(), any());

		filter.doFilter(request, response, chain);

		org.mockito.ArgumentCaptor<String> id = org.mockito.ArgumentCaptor.forClass(String.class);
		verify(response).setHeader(org.mockito.ArgumentMatchers.eq("X-Request-ID"), id.capture());
		assertTrue(Pattern.matches("[0-9a-f-]{36}", id.getValue()));
		assertNull(MDC.get("correlationId"));
	}
}
