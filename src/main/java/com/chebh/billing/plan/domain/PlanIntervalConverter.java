package com.chebh.billing.plan.domain;

import java.util.Locale;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

@Converter
public class PlanIntervalConverter implements AttributeConverter<PlanInterval, String> {

	@Override
	public String convertToDatabaseColumn(PlanInterval value) {
		return value == null ? null : value.name().toLowerCase(Locale.ROOT);
	}

	@Override
	public PlanInterval convertToEntityAttribute(String value) {
		return value == null ? null : PlanInterval.valueOf(value.toUpperCase(Locale.ROOT));
	}
}
