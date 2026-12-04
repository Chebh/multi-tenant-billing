package com.chebh.billing.shared.security;

import java.io.IOException;
import java.net.URI;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

import com.chebh.billing.tenant.domain.Tenant;
import com.chebh.billing.tenant.domain.TenantStatus;
import com.chebh.billing.tenant.repository.TenantRepository;

import tools.jackson.databind.ObjectMapper;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

public class TenantFilter extends OncePerRequestFilter {

	private final TenantRepository tenantRepository;
	private final ObjectMapper objectMapper;

	public TenantFilter(TenantRepository tenantRepository, ObjectMapper objectMapper) {
		this.tenantRepository = tenantRepository;
		this.objectMapper = objectMapper;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		String path = request.getServletPath();
		return path.startsWith("/actuator")
				|| ("POST".equals(request.getMethod()) && "/api/v1/tenants".equals(path));
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
			FilterChain filterChain) throws ServletException, IOException {
		String value = request.getHeader("X-Tenant-ID");
		if (value == null || value.isBlank()) {
			writeProblem(response, HttpStatus.BAD_REQUEST, "X-Tenant-ID header is required", "MISSING_TENANT_ID");
			return;
		}

		UUID tenantId;
		try {
			tenantId = UUID.fromString(value);
		} catch (IllegalArgumentException exception) {
			writeProblem(response, HttpStatus.BAD_REQUEST, "X-Tenant-ID must be a UUID", "INVALID_TENANT_ID");
			return;
		}

		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		if (!(authentication instanceof JwtAuthenticationToken jwtAuthentication)) {
			writeProblem(response, HttpStatus.FORBIDDEN, "A tenant-scoped JWT is required", "INVALID_TENANT_AUTH");
			return;
		}
		boolean platformAdmin = authentication.getAuthorities().stream()
				.anyMatch(authority -> authority.getAuthority().equals("SCOPE_billing:admin"));
		String tokenTenantId = jwtAuthentication.getToken().getClaimAsString("tenant_id");
		if (!platformAdmin && !tenantId.toString().equals(tokenTenantId)) {
			writeProblem(response, HttpStatus.FORBIDDEN, "JWT tenant_id must match X-Tenant-ID",
					"TENANT_MISMATCH");
			return;
		}

		TenantContext.setTenantId(tenantId);
		try {
			Tenant tenant = tenantRepository.findById(tenantId).orElse(null);
			if (tenant == null) {
				writeProblem(response, HttpStatus.NOT_FOUND, "Tenant not found", "TENANT_NOT_FOUND");
				return;
			}
			if (tenant.getStatus() == TenantStatus.CANCELLED) {
				writeProblem(response, HttpStatus.FORBIDDEN, "Tenant is cancelled", "TENANT_CANCELLED");
				return;
			}

			filterChain.doFilter(request, response);
		} finally {
			TenantContext.clear();
		}
	}

	private void writeProblem(HttpServletResponse response, HttpStatus status, String detail, String code)
			throws IOException {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
		problem.setType(URI.create("about:blank"));
		problem.setProperty("code", code);
		response.setStatus(status.value());
		response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
		objectMapper.writeValue(response.getOutputStream(), problem);
	}
}
