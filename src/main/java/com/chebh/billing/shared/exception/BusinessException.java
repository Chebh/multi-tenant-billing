package com.chebh.billing.shared.exception;

public class BusinessException extends BillingException {

	public BusinessException(ErrorCode errorCode, String message) {
		super(errorCode, message);
	}
}
