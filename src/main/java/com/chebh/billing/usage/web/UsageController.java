package com.chebh.billing.usage.web;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.chebh.billing.usage.service.UsageService;
import com.chebh.billing.usage.web.dto.UsageRecordRequest;
import com.chebh.billing.usage.web.dto.UsageRecordResponse;

import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/subscriptions/{subscriptionId}/usage-records")
public class UsageController {

	private final UsageService usageService;

	public UsageController(UsageService usageService) {
		this.usageService = usageService;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public UsageRecordResponse record(@PathVariable UUID subscriptionId,
			@Parameter(required = true, description = "Required idempotency key for this usage record")
			@RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
			@Valid @RequestBody UsageRecordRequest request) {
		return usageService.record(subscriptionId, request, idempotencyKey);
	}
}
