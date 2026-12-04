package com.chebh.billing.shared.exception;

public class RateLimitExceededException extends RuntimeException {

	private final int retryAfterSeconds;

	public RateLimitExceededException(int retryAfterSeconds) {
		super("Tenant write limit exceeded");
		this.retryAfterSeconds = retryAfterSeconds;
	}

	public int getRetryAfterSeconds() {
		return retryAfterSeconds;
	}
}
