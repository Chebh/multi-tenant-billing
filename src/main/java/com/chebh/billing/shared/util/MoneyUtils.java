package com.chebh.billing.shared.util;

import java.math.BigDecimal;
import java.math.RoundingMode;

import com.chebh.billing.shared.exception.BusinessException;
import com.chebh.billing.shared.exception.ErrorCode;

public final class MoneyUtils {

	private MoneyUtils() {
	}

	public static BigDecimal minorUnits(BigDecimal amount) {
		BigDecimal normalized;
		try {
			normalized = amount.setScale(0, RoundingMode.UNNECESSARY);
		} catch (ArithmeticException exception) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Amounts must be whole minor units");
		}
		if (normalized.precision() > 19) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Amount exceeds 19 minor-unit digits");
		}
		return normalized;
	}
}
