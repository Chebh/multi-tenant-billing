package com.chebh.billing.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springdoc.core.customizers.OpenApiCustomizer;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;

@Configuration
public class OpenApiConfig {

	@Bean
	OpenAPI billingOpenApi() {
		return new OpenAPI().info(new Info()
				.title("Multi-Tenant Billing API")
				.version("v1")
				.description("Tenant-scoped subscription billing and invoicing API."));
	}

	@Bean
	OpenApiCustomizer problemDetailsResponses() {
		return openApi -> {
			if (openApi.getComponents() == null) {
				openApi.setComponents(new Components());
			}
			openApi.getComponents().addSchemas("BillingProblem", new ObjectSchema()
					.addProperty("type", new StringSchema().format("uri"))
					.addProperty("title", new StringSchema())
					.addProperty("status", new IntegerSchema())
					.addProperty("detail", new StringSchema())
					.addProperty("instance", new StringSchema().format("uri"))
					.addProperty("code", new StringSchema()));
			openApi.getPaths().forEach((path, item) -> {
				if (!path.startsWith("/api/v1/")) {
					return;
				}
				item.readOperations().forEach(operation -> {
					ApiResponses responses = operation.getResponses();
					if (responses == null) {
						responses = new ApiResponses();
						operation.setResponses(responses);
					}
					for (String status : new String[] { "400", "401", "403", "404", "409", "500" }) {
						ApiResponse response = responses.get(status);
						if (response == null) {
							response = new ApiResponse().description("Problem details");
							responses.addApiResponse(status, response);
						}
						response.setContent(new Content().addMediaType("application/problem+json",
								new MediaType().schema(new Schema<>().$ref("#/components/schemas/BillingProblem"))));
					}
				});
			});
		};
	}
}
