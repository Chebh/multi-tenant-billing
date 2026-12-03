package com.chebh.billing.invoice.domain;

import java.util.Locale;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

@Converter
public class InvoiceStatusConverter implements AttributeConverter<InvoiceStatus, String> {

	@Override
	public String convertToDatabaseColumn(InvoiceStatus status) {
		return status == null ? null : status.name().toLowerCase(Locale.ROOT);
	}

	@Override
	public InvoiceStatus convertToEntityAttribute(String value) {
		return value == null ? null : InvoiceStatus.valueOf(value.toUpperCase(Locale.ROOT));
	}
}
