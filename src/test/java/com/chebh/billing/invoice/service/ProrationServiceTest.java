package com.chebh.billing.invoice.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

class ProrationServiceTest {

	private final ProrationService prorationService = new ProrationService();

	@Test
	void proratesUnusedTimeAndReturnsNetCharge() {
		OffsetDateTime start = OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
		OffsetDateTime end = start.plusDays(30);

		ProrationService.ProrationResult result = prorationService.calculate(
				BigDecimal.valueOf(1_000), 1, BigDecimal.valueOf(2_000), 1, start, end, start.plusDays(15));

		assertEquals(BigDecimal.valueOf(500), result.creditMinor());
		assertEquals(BigDecimal.valueOf(1_000), result.chargeMinor());
		assertEquals(BigDecimal.valueOf(500), result.netMinor());
	}

	@Test
	void proratesSeatChangesAndCreditsDowngrades() {
		OffsetDateTime start = OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
		OffsetDateTime end = start.plusDays(30);

		ProrationService.ProrationResult result = prorationService.calculate(
				BigDecimal.valueOf(1_000), 4, BigDecimal.valueOf(500), 2, start, end, start.plusDays(15));

		assertEquals(BigDecimal.valueOf(2_000), result.creditMinor());
		assertEquals(BigDecimal.valueOf(500), result.chargeMinor());
		assertEquals(BigDecimal.valueOf(-1_500), result.netMinor());
	}

	@Test
	void roundsHalfMinorUnitsUpBeforeSubtracting() {
		OffsetDateTime start = OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
		var result = prorationService.calculate(BigDecimal.ONE, 1, BigDecimal.ZERO, 1,
				start, start.plusDays(2), start.plusDays(1));
		assertEquals(BigDecimal.ONE, result.creditMinor());
		assertEquals(BigDecimal.valueOf(-1), result.netMinor());
	}

	@Test
	void clampsProrationToTheCurrentPeriod() {
		OffsetDateTime start = OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
		OffsetDateTime end = start.plusDays(30);

		assertEquals(BigDecimal.valueOf(1_000), prorationService.calculate(
				BigDecimal.valueOf(1_000), 1, BigDecimal.valueOf(2_000), 1, start, end, start.minusDays(1)).netMinor());
		assertEquals(BigDecimal.ZERO, prorationService.calculate(
				BigDecimal.valueOf(1_000), 1, BigDecimal.valueOf(2_000), 1, start, end, end.plusDays(1)).netMinor());
	}

	@Test
	void rejectsInvalidPeriodOrQuantity() {
		OffsetDateTime start = OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);

		assertThrows(IllegalArgumentException.class, () -> prorationService.calculate(
				BigDecimal.valueOf(1_000), 1, BigDecimal.valueOf(2_000), 1, start, start, start));
		assertThrows(IllegalArgumentException.class, () -> prorationService.calculate(
				BigDecimal.valueOf(1_000), 0, BigDecimal.valueOf(2_000), 1, start, start.plusDays(30), start));
	}
}
