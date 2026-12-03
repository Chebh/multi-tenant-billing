package com.chebh.billing.shared.exception;

public class ResourceNotFoundException extends BillingException {

	public ResourceNotFoundException(ErrorCode errorCode, String message) {
		super(errorCode, message);
	}
}
