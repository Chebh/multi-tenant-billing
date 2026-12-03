package com.chebh.billing.subscription.domain;

import java.util.Locale;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

@Converter
public class SubscriptionStatusConverter implements AttributeConverter<SubscriptionStatus, String> {

	@Override
	public String convertToDatabaseColumn(SubscriptionStatus status) {
		return status == null ? null : status.name().toLowerCase(Locale.ROOT);
	}

	@Override
	public SubscriptionStatus convertToEntityAttribute(String value) {
		return value == null ? null : SubscriptionStatus.valueOf(value.toUpperCase(Locale.ROOT));
	}
}
