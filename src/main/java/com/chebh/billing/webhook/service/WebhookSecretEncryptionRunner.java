package com.chebh.billing.webhook.service;

import java.util.List;
import java.util.UUID;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.chebh.billing.shared.security.TenantContext;
import com.chebh.billing.tenant.domain.Tenant;
import com.chebh.billing.tenant.repository.TenantRepository;

@Component
public class WebhookSecretEncryptionRunner implements ApplicationRunner {

	private final JdbcTemplate jdbcTemplate;
	private final WebhookSecretCipher cipher;
	private final TenantRepository tenantRepository;
	private final TransactionTemplate transactionTemplate;

	public WebhookSecretEncryptionRunner(JdbcTemplate jdbcTemplate, WebhookSecretCipher cipher,
			TenantRepository tenantRepository, TransactionTemplate transactionTemplate) {
		this.jdbcTemplate = jdbcTemplate;
		this.cipher = cipher;
		this.tenantRepository = tenantRepository;
		this.transactionTemplate = transactionTemplate;
	}

	@Override
	public void run(ApplicationArguments args) {
		for (Tenant tenant : tenantRepository.findAll()) {
			TenantContext.setTenantId(tenant.getId());
			try {
				transactionTemplate.execute(status -> {
					encryptLegacySecrets();
					return null;
				});
			} finally {
				TenantContext.clear();
			}
		}
	}

	private void encryptLegacySecrets() {
		List<LegacySecret> legacySecrets = jdbcTemplate.query(
				"SELECT id, signing_secret FROM webhook_endpoints WHERE signing_secret NOT LIKE 'enc:v1:%'",
				(result, row) -> new LegacySecret(
						result.getObject("id", UUID.class), result.getString("signing_secret")));
		for (LegacySecret secret : legacySecrets) {
			jdbcTemplate.update(
					"UPDATE webhook_endpoints SET signing_secret = ?, updated_at = now(), version = version + 1 "
							+ "WHERE id = ? AND signing_secret = ?",
					cipher.encrypt(secret.value()), secret.id(), secret.value());
		}
	}

	private record LegacySecret(UUID id, String value) {
	}
}
