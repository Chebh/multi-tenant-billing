package com.chebh.billing.payment.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.chebh.billing.shared.exception.BusinessException;
import com.chebh.billing.shared.exception.ErrorCode;

class IdempotencyServiceTest {

	private final IdempotencyService service = new IdempotencyService(mock(JdbcTemplate.class),
			mock(tools.jackson.databind.ObjectMapper.class));

	@Test
	void trimsValidKeyAndTreatsMissingKeyAsOptional() {
		assertEquals("key-1", service.normalizeKey("  key-1  "));
		assertNull(service.normalizeKey(null));
	}

	@Test
	void rejectsBlankAndOverlongKeys() {
		BusinessException blank = assertThrows(BusinessException.class, () -> service.normalizeKey("   "));
		BusinessException overlong = assertThrows(
				BusinessException.class, () -> service.normalizeKey("k".repeat(256)));

		assertEquals(ErrorCode.VALIDATION_ERROR, blank.getErrorCode());
		assertEquals(ErrorCode.VALIDATION_ERROR, overlong.getErrorCode());
	}
}
