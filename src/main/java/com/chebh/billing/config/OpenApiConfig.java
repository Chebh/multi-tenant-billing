package com.chebh.billing.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;

@Configuration
public class OpenApiConfig {

	@Bean
	OpenAPI billingOpenApi() {
		return new OpenAPI().info(new Info()
				.title("Multi-Tenant Billing API")
				.version("v1")
				.description("Tenant-scoped subscription billing and invoicing API."));
	}
}
