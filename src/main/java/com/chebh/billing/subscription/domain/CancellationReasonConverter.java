package com.chebh.billing.subscription.domain;

import java.util.Locale;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

@Converter
public class CancellationReasonConverter implements AttributeConverter<CancellationReason, String> {

	@Override
	public String convertToDatabaseColumn(CancellationReason reason) {
		return reason == null ? null : reason.name().toLowerCase(Locale.ROOT);
	}

	@Override
	public CancellationReason convertToEntityAttribute(String value) {
		return value == null ? null : CancellationReason.valueOf(value.toUpperCase(Locale.ROOT));
	}
}
