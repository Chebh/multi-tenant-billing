package com.chebh.billing.subscription.web;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.chebh.billing.billing.service.ChangePlanService;
import com.chebh.billing.subscription.service.SubscriptionLifecycleService;
import com.chebh.billing.subscription.service.SubscriptionService;
import com.chebh.billing.subscription.web.dto.CancelSubscriptionRequest;
import com.chebh.billing.subscription.web.dto.ChangePlanRequest;
import com.chebh.billing.subscription.web.dto.QuantityUpdateRequest;
import com.chebh.billing.subscription.web.dto.SubscriptionCreateRequest;
import com.chebh.billing.subscription.web.dto.SubscriptionResponse;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/subscriptions")
public class SubscriptionController {

	private final SubscriptionService subscriptionService;
	private final SubscriptionLifecycleService lifecycleService;
	private final ChangePlanService changePlanService;

	public SubscriptionController(SubscriptionService subscriptionService,
			SubscriptionLifecycleService lifecycleService, ChangePlanService changePlanService) {
		this.subscriptionService = subscriptionService;
		this.lifecycleService = lifecycleService;
		this.changePlanService = changePlanService;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public SubscriptionResponse create(@RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
			@Valid @RequestBody SubscriptionCreateRequest request) {
		return subscriptionService.create(request, idempotencyKey);
	}

	@GetMapping("/{id}")
	public SubscriptionResponse get(@PathVariable UUID id) {
		return subscriptionService.get(id);
	}

	@PatchMapping("/{id}/cancel")
	public SubscriptionResponse cancel(@PathVariable UUID id,
			@RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
			@Valid @RequestBody CancelSubscriptionRequest request) {
		return lifecycleService.cancel(id, request, idempotencyKey);
	}

	@PostMapping("/{id}/reactivate")
	public SubscriptionResponse reactivate(@PathVariable UUID id,
			@RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey) {
		return lifecycleService.reactivate(id, idempotencyKey);
	}

	@PostMapping("/{id}/pause")
	public SubscriptionResponse pause(@PathVariable UUID id,
			@RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey) {
		return lifecycleService.pause(id, idempotencyKey);
	}

	@PostMapping("/{id}/resume")
	public SubscriptionResponse resume(@PathVariable UUID id,
			@RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey) {
		return lifecycleService.resume(id, idempotencyKey);
	}

	@PatchMapping("/{id}/plan")
	public SubscriptionResponse changePlan(@PathVariable UUID id,
			@RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
			@Valid @RequestBody ChangePlanRequest request) {
		return changePlanService.changePlan(id, request, idempotencyKey);
	}

	@PatchMapping("/{id}/quantity")
	public SubscriptionResponse updateQuantity(@PathVariable UUID id,
			@RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
			@Valid @RequestBody QuantityUpdateRequest request) {
		return changePlanService.updateQuantity(id, request, idempotencyKey);
	}
}
