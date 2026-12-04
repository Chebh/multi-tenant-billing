package com.chebh.billing.shared.ratelimit;

import java.util.List;

import org.springframework.http.server.PathContainer;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

import com.chebh.billing.shared.exception.RateLimitExceededException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Component
public class TenantWriteRateLimitInterceptor implements HandlerInterceptor {

	private static final List<PathPattern> RATE_LIMITED_POST_PATHS = List.of(
			parse("/api/v1/subscriptions"),
			parse("/api/v1/invoices/{invoiceId}/payment-attempts"),
			parse("/api/v1/invoices/{invoiceId}/retry-payment"),
			parse("/api/v1/webhooks"));

	private final TenantWriteRateLimitService rateLimitService;

	public TenantWriteRateLimitInterceptor(TenantWriteRateLimitService rateLimitService) {
		this.rateLimitService = rateLimitService;
	}

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
		if (!"POST".equals(request.getMethod())
				|| !isRateLimitedPath(pathWithinApplication(request))) {
			return true;
		}

		TenantWriteRateLimitService.RateLimitResult result = rateLimitService.recordWrite();
		if (!result.isAllowed()) {
			throw new RateLimitExceededException(result.retryAfterSeconds());
		}
		return true;
	}

	private boolean isRateLimitedPath(String path) {
		PathContainer requestPath = PathContainer.parsePath(path);
		return RATE_LIMITED_POST_PATHS.stream().anyMatch(pattern -> pattern.matches(requestPath));
	}

	private String pathWithinApplication(HttpServletRequest request) {
		return request.getRequestURI().substring(request.getContextPath().length());
	}

	private static PathPattern parse(String pattern) {
		return new PathPatternParser().parse(pattern);
	}
}
