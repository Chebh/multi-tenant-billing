package com.chebh.billing.config;

import javax.sql.DataSource;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.orm.jpa.JpaTransactionManager;

import com.chebh.billing.shared.security.TenantFilter;
import com.chebh.billing.tenant.repository.TenantRepository;

import tools.jackson.databind.ObjectMapper;

import jakarta.persistence.EntityManagerFactory;

@Configuration
public class MultiTenancyConfig {

	@Bean
	JpaTransactionManager transactionManager(EntityManagerFactory entityManagerFactory, DataSource dataSource) {
		return new TenantRlsTransactionManager(entityManagerFactory, dataSource);
	}

	@Bean
	FilterRegistrationBean<TenantFilter> tenantFilterRegistration(
			TenantRepository tenantRepository, ObjectMapper objectMapper) {
		FilterRegistrationBean<TenantFilter> registration = new FilterRegistrationBean<>();
		registration.setFilter(new TenantFilter(tenantRepository, objectMapper));
		registration.setOrder(Ordered.LOWEST_PRECEDENCE - 10);
		registration.addUrlPatterns("/*");
		return registration;
	}
}
