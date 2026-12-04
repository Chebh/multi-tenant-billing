package com.chebh.billing.config;

import java.sql.PreparedStatement;
import java.util.UUID;

import javax.sql.DataSource;

import org.hibernate.Session;
import org.springframework.orm.jpa.EntityManagerFactoryUtils;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.TransactionDefinition;

import com.chebh.billing.shared.security.TenantContext;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;

final class TenantRlsTransactionManager extends JpaTransactionManager {

	private final EntityManagerFactory entityManagerFactory;

	TenantRlsTransactionManager(EntityManagerFactory entityManagerFactory, DataSource dataSource) {
		super(entityManagerFactory);
		this.entityManagerFactory = entityManagerFactory;
		setDataSource(dataSource);
	}

	@Override
	protected void doBegin(Object transaction, TransactionDefinition definition) {
		super.doBegin(transaction, definition);
		UUID tenantId = TenantContext.getTenantId().orElse(null);
		if (tenantId == null) {
			return;
		}

		EntityManager entityManager = EntityManagerFactoryUtils
				.getTransactionalEntityManager(entityManagerFactory);
		if (entityManager == null) {
			throw new IllegalStateException("Tenant transaction started without a bound EntityManager");
		}
		entityManager.unwrap(Session.class).doWork(connection -> {
			try (PreparedStatement statement = connection
					.prepareStatement("SELECT set_config('app.tenant_id', ?, true)")) {
				statement.setString(1, tenantId.toString());
				statement.execute();
			}
		});
	}
}
