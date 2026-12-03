package com.chebh.billing.shared.exception;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotReadableException;

class GlobalExceptionHandlerTest {

	private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

	@Test
	void malformedJsonReturnsProblemDetails() {
		var response = handler.handleUnexpected(new HttpMessageNotReadableException(
				"bad JSON", mock(HttpInputMessage.class)));
		assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
		assertEquals(MediaType.APPLICATION_PROBLEM_JSON, response.getHeaders().getContentType());
		assertEquals(400, response.getBody().getStatus());
	}

	@Test
	void unexpectedErrorsDoNotExposeInternalDetails() {
		var response = handler.handleUnexpected(new IllegalStateException("internal detail"));
		assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
		assertEquals(MediaType.APPLICATION_PROBLEM_JSON, response.getHeaders().getContentType());
		assertFalse(response.getBody().getDetail().contains("internal detail"));
	}
}
