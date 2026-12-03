package com.chebh.billing.invoice.domain;

import java.util.Locale;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

@Converter
public class InvoiceTypeConverter implements AttributeConverter<InvoiceType, String> {

	@Override
	public String convertToDatabaseColumn(InvoiceType type) {
		return type == null ? null : type.name().toLowerCase(Locale.ROOT);
	}

	@Override
	public InvoiceType convertToEntityAttribute(String value) {
		return value == null ? null : InvoiceType.valueOf(value.toUpperCase(Locale.ROOT));
	}
}
