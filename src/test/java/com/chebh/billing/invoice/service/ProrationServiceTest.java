package com.chebh.billing.invoice.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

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
				1_000, 1, 2_000, 1, start, end, start.plusDays(15));

		assertEquals(500, result.creditMinor());
		assertEquals(1_000, result.chargeMinor());
		assertEquals(500, result.netMinor());
	}

	@Test
	void proratesSeatChangesAndCreditsDowngrades() {
		OffsetDateTime start = OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
		OffsetDateTime end = start.plusDays(30);

		ProrationService.ProrationResult result = prorationService.calculate(
				1_000, 4, 500, 2, start, end, start.plusDays(15));

		assertEquals(2_000, result.creditMinor());
		assertEquals(500, result.chargeMinor());
		assertEquals(-1_500, result.netMinor());
	}

	@Test
	void clampsProrationToTheCurrentPeriod() {
		OffsetDateTime start = OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
		OffsetDateTime end = start.plusDays(30);

		assertEquals(1_000, prorationService.calculate(
				1_000, 1, 2_000, 1, start, end, start.minusDays(1)).netMinor());
		assertEquals(0, prorationService.calculate(
				1_000, 1, 2_000, 1, start, end, end.plusDays(1)).netMinor());
	}

	@Test
	void rejectsInvalidPeriodOrQuantity() {
		OffsetDateTime start = OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);

		assertThrows(IllegalArgumentException.class, () -> prorationService.calculate(
				1_000, 1, 2_000, 1, start, start, start));
		assertThrows(IllegalArgumentException.class, () -> prorationService.calculate(
				1_000, 0, 2_000, 1, start, start.plusDays(30), start));
	}
}
