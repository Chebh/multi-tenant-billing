package com.chebh.billing.shared.exception;

public class BusinessException extends BillingException {

	public BusinessException(ErrorCode errorCode, String message) {
		super(errorCode, message);
	}

	public BusinessException(ErrorCode errorCode, String message, Throwable cause) {
		super(errorCode, message, cause);
	}
}
