package com.chebh.billing.payment.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.chebh.billing.payment.domain.PaymentStatus;

@Component
public class PaymentSimulator {

	@Value("${billing.payments.scheduled-success:true}")
	private boolean scheduledSuccess = true;

	public PaymentStatus simulate(boolean succeed) {
		return succeed ? PaymentStatus.SUCCEEDED : PaymentStatus.FAILED;
	}

	public boolean scheduledPaymentSucceeds() {
		return scheduledSuccess;
	}
}
