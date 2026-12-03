package com.chebh.billing.shared.exception;

public class ConflictException extends BillingException {

	public ConflictException(ErrorCode errorCode, String message) {
		super(errorCode, message);
	}
}
