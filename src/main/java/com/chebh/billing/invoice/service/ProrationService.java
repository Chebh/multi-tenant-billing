package com.chebh.billing.invoice.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.OffsetDateTime;

import org.springframework.stereotype.Service;

@Service
public class ProrationService {

	public ProrationResult calculate(BigDecimal oldUnitPriceMinor, int oldQuantity,
			BigDecimal newUnitPriceMinor, int newQuantity, OffsetDateTime periodStart,
			OffsetDateTime periodEnd, OffsetDateTime at) {
		if (oldUnitPriceMinor.signum() < 0 || newUnitPriceMinor.signum() < 0) {
			throw new IllegalArgumentException("Unit prices cannot be negative");
		}
		if (oldQuantity < 1 || newQuantity < 1) {
			throw new IllegalArgumentException("Quantities must be positive");
		}
		long totalMillis = Duration.between(periodStart, periodEnd).toMillis();
		if (totalMillis <= 0) {
			throw new IllegalArgumentException("Period end must be after period start");
		}

		OffsetDateTime boundedAt = at.isBefore(periodStart) ? periodStart
				: at.isAfter(periodEnd) ? periodEnd : at;
		long remainingMillis = Duration.between(boundedAt, periodEnd).toMillis();
		BigDecimal creditMinor = proratedAmount(oldUnitPriceMinor, oldQuantity, remainingMillis, totalMillis);
		BigDecimal chargeMinor = proratedAmount(newUnitPriceMinor, newQuantity, remainingMillis, totalMillis);
		return new ProrationResult(creditMinor, chargeMinor, chargeMinor.subtract(creditMinor));
	}

	private BigDecimal proratedAmount(BigDecimal unitPriceMinor, int quantity, long remainingMillis, long totalMillis) {
		return unitPriceMinor
				.multiply(BigDecimal.valueOf(quantity))
				.multiply(BigDecimal.valueOf(remainingMillis))
				.divide(BigDecimal.valueOf(totalMillis), 0, RoundingMode.HALF_UP);
	}

	public record ProrationResult(BigDecimal creditMinor, BigDecimal chargeMinor, BigDecimal netMinor) {
	}
}
