package com.chebh.billing.tenant.domain;

import java.util.Locale;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

@Converter
public class TenantStatusConverter implements AttributeConverter<TenantStatus, String> {

	@Override
	public String convertToDatabaseColumn(TenantStatus status) {
		return status == null ? null : status.name().toLowerCase(Locale.ROOT);
	}

	@Override
	public TenantStatus convertToEntityAttribute(String value) {
		return value == null ? null : TenantStatus.valueOf(value.toUpperCase(Locale.ROOT));
	}
}
