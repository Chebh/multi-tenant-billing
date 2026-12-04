package com.chebh.billing.shared.exception;

import java.net.URI;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler {

	private static final Logger LOGGER = LoggerFactory.getLogger(GlobalExceptionHandler.class);

	@ExceptionHandler(RateLimitExceededException.class)
	public ResponseEntity<ProblemDetail> handleRateLimitExceeded(RateLimitExceededException exception) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS,
				exception.getMessage());
		problem.setType(URI.create("about:blank"));
		problem.setProperty("code", "RATE_LIMIT_EXCEEDED");
		return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
				.header(HttpHeaders.RETRY_AFTER, Integer.toString(exception.getRetryAfterSeconds()))
				.contentType(MediaType.APPLICATION_PROBLEM_JSON)
				.body(problem);
	}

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

	@ExceptionHandler(Exception.class)
	public ResponseEntity<ProblemDetail> handleUnexpected(Exception exception) {
		if (exception instanceof ErrorResponse error) {
			return ResponseEntity.status(error.getStatusCode()).headers(error.getHeaders())
					.contentType(MediaType.APPLICATION_PROBLEM_JSON).body(error.getBody());
		}
		if (exception instanceof HttpMessageNotReadableException || exception instanceof TypeMismatchException) {
			ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Invalid request");
			return ResponseEntity.badRequest().contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
		}
		LOGGER.error("Unhandled API error", exception);
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR,
				"An unexpected error occurred");
		return ResponseEntity.internalServerError().contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
	}
}
