package com.chebh.billing.webhook.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

@Converter
public class DeliveryStatusConverter implements AttributeConverter<DeliveryStatus, String> {

	@Override
	public String convertToDatabaseColumn(DeliveryStatus status) {
		return status == null ? null : status.name().toLowerCase();
	}

	@Override
	public DeliveryStatus convertToEntityAttribute(String value) {
		return value == null ? null : DeliveryStatus.valueOf(value.toUpperCase());
	}
}
