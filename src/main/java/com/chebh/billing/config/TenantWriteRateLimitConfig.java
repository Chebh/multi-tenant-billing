package com.chebh.billing.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import com.chebh.billing.shared.ratelimit.TenantWriteRateLimitInterceptor;

@Configuration
public class TenantWriteRateLimitConfig implements WebMvcConfigurer {

	private final TenantWriteRateLimitInterceptor rateLimitInterceptor;

	public TenantWriteRateLimitConfig(TenantWriteRateLimitInterceptor rateLimitInterceptor) {
		this.rateLimitInterceptor = rateLimitInterceptor;
	}

	@Override
	public void addInterceptors(InterceptorRegistry registry) {
		registry.addInterceptor(rateLimitInterceptor);
	}
}
