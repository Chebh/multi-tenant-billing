package com.chebh.billing.payment.domain;

import java.util.Locale;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

@Converter
public class PaymentStatusConverter implements AttributeConverter<PaymentStatus, String> {

	@Override
	public String convertToDatabaseColumn(PaymentStatus status) {
		return status == null ? null : status.name().toLowerCase(Locale.ROOT);
	}

	@Override
	public PaymentStatus convertToEntityAttribute(String value) {
		return value == null ? null : PaymentStatus.valueOf(value.toUpperCase(Locale.ROOT));
	}
}
