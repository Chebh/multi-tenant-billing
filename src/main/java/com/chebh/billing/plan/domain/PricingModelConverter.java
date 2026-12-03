package com.chebh.billing.plan.domain;

import java.util.Locale;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

@Converter
public class PricingModelConverter implements AttributeConverter<PricingModel, String> {

	@Override
	public String convertToDatabaseColumn(PricingModel value) {
		return value == null ? null : value.name().toLowerCase(Locale.ROOT);
	}

	@Override
	public PricingModel convertToEntityAttribute(String value) {
		return value == null ? null : PricingModel.valueOf(value.toUpperCase(Locale.ROOT));
	}
}
