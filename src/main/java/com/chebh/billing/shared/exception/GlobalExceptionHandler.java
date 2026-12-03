package com.chebh.billing.shared.exception;

import java.net.URI;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler {

	@ExceptionHandler(BillingException.class)
	public ResponseEntity<ProblemDetail> handleBillingException(BillingException exception) {
		HttpStatus status = switch (exception.getErrorCode()) {
			case TENANT_NOT_FOUND, PLAN_NOT_FOUND, SUBSCRIPTION_NOT_FOUND, INVOICE_NOT_FOUND,
					WEBHOOK_NOT_FOUND ->
					HttpStatus.NOT_FOUND;
			case TENANT_SLUG_CONFLICT, PLAN_CODE_CONFLICT, PLAN_INACTIVE, INVALID_STATE,
					IDEMPOTENCY_KEY_REUSED ->
					HttpStatus.CONFLICT;
			case TENANT_INACTIVE -> HttpStatus.FORBIDDEN;
			case VALIDATION_ERROR -> HttpStatus.BAD_REQUEST;
		};
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, exception.getMessage());
		problem.setType(URI.create("about:blank"));
		problem.setProperty("code", exception.getErrorCode().name());
		return ResponseEntity.status(status).body(problem);
	}

	@ExceptionHandler(MethodArgumentNotValidException.class)
	public ResponseEntity<ProblemDetail> handleValidation(MethodArgumentNotValidException exception) {
		Map<String, String> errors = exception.getBindingResult().getFieldErrors().stream()
				.collect(Collectors.toMap(
						error -> error.getField(),
						error -> error.getDefaultMessage() == null ? "Invalid value" : error.getDefaultMessage(),
						(first, next) -> first));
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
				"Request validation failed");
		problem.setType(URI.create("about:blank"));
		problem.setProperty("code", ErrorCode.VALIDATION_ERROR.name());
		problem.setProperty("errors", errors);
		return ResponseEntity.badRequest().body(problem);
	}

	@ExceptionHandler(DataIntegrityViolationException.class)
	public ResponseEntity<ProblemDetail> handleDataConflict(DataIntegrityViolationException exception) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
				"The request conflicts with an existing resource");
		problem.setType(URI.create("about:blank"));
		problem.setProperty("code", "DATA_CONFLICT");
		return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
	}
}
