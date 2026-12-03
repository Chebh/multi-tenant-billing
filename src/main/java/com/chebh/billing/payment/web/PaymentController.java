package com.chebh.billing.payment.web;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.chebh.billing.payment.service.PaymentService;
import com.chebh.billing.payment.web.dto.PaymentAttemptResponse;
import com.chebh.billing.payment.web.dto.PaymentSimulationRequest;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/invoices/{invoiceId}/payment-attempts")
public class PaymentController {

	private final PaymentService paymentService;

	public PaymentController(PaymentService paymentService) {
		this.paymentService = paymentService;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public PaymentAttemptResponse simulate(@PathVariable UUID invoiceId,
			@RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
			@Valid @RequestBody PaymentSimulationRequest request) {
		return PaymentAttemptResponse.from(
				paymentService.simulatePayment(invoiceId, request.succeed(), idempotencyKey));
	}

	@GetMapping
	public List<PaymentAttemptResponse> list(@PathVariable UUID invoiceId) {
		return paymentService.listAttempts(invoiceId).stream()
				.map(PaymentAttemptResponse::from)
				.toList();
	}
}
