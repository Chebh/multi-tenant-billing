package com.chebh.billing.shared.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import com.chebh.billing.shared.exception.BusinessException;

class MoneyUtilsTest {

	@Test
	void acceptsWholeMinorUnitsWithinDatabasePrecision() {
		assertEquals(new BigDecimal("9999999999999999999"),
				MoneyUtils.minorUnits(new BigDecimal("9999999999999999999.00")));
	}

	@Test
	void rejectsFractionsAndValuesOutsideDatabasePrecision() {
		assertThrows(BusinessException.class, () -> MoneyUtils.minorUnits(new BigDecimal("1.5")));
		assertThrows(BusinessException.class, () -> MoneyUtils.minorUnits(new BigDecimal("10000000000000000000")));
	}
}
