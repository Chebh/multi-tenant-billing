package com.chebh.billing.plan.web;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.chebh.billing.plan.service.PlanService;
import com.chebh.billing.plan.web.dto.PlanRequest;
import com.chebh.billing.plan.web.dto.PlanResponse;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/plans")
public class PlanController {

	private final PlanService planService;

	public PlanController(PlanService planService) {
		this.planService = planService;
	}

	@GetMapping
	public List<PlanResponse> list() {
		return planService.list().stream().map(PlanResponse::from).toList();
	}

	@GetMapping("/{id}")
	public PlanResponse get(@PathVariable UUID id) {
		return PlanResponse.from(planService.get(id));
	}

	@PostMapping
	public ResponseEntity<PlanResponse> create(
			@RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
			@Valid @RequestBody PlanRequest request) {
		PlanResponse response = PlanResponse.from(planService.create(request, idempotencyKey));
		return ResponseEntity.created(URI.create("/api/v1/plans/" + response.id())).body(response);
	}

	@PutMapping("/{id}")
	public PlanResponse update(@PathVariable UUID id, @Valid @RequestBody PlanRequest request) {
		return PlanResponse.from(planService.update(id, request));
	}

	@PatchMapping("/{id}/archive")
	public PlanResponse archive(@PathVariable UUID id) {
		return PlanResponse.from(planService.setActive(id, false));
	}

	@PatchMapping("/{id}/activate")
	public PlanResponse activate(@PathVariable UUID id) {
		return PlanResponse.from(planService.setActive(id, true));
	}
}
