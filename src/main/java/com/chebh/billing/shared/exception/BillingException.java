package com.chebh.billing.shared.exception;

public class BillingException extends RuntimeException {

	private final ErrorCode errorCode;

	public BillingException(ErrorCode errorCode, String message) {
		super(message);
		this.errorCode = errorCode;
	}

	public BillingException(ErrorCode errorCode, String message, Throwable cause) {
		super(message, cause);
		this.errorCode = errorCode;
	}

	public ErrorCode getErrorCode() {
		return errorCode;
	}
}
