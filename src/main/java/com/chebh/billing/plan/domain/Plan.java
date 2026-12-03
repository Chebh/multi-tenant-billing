package com.chebh.billing.plan.domain;

import java.math.BigDecimal;

import org.hibernate.annotations.SQLRestriction;

import com.chebh.billing.shared.domain.BaseEntity;
import com.chebh.billing.shared.util.MoneyUtils;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@Entity
@Table(name = "plans", uniqueConstraints = @UniqueConstraint(columnNames = { "tenant_id", "code" }))
@SQLRestriction("deleted = false")
public class Plan extends BaseEntity {

	@Column(nullable = false)
	private String name;

	@Column(nullable = false, length = 100)
	private String code;

	@Column(length = 2000)
	private String description;

	@Convert(converter = PricingModelConverter.class)
	@Column(name = "pricing_model", nullable = false, length = 32)
	private PricingModel pricingModel;

	@Convert(converter = PlanIntervalConverter.class)
	@Column(name = "billing_interval", nullable = false, length = 32)
	private PlanInterval billingInterval;

	@Column(name = "amount_minor", nullable = false, precision = 19, scale = 0)
	private BigDecimal amountMinor;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(nullable = false, length = 3, columnDefinition = "char(3)")
	private String currency;

	@Column(name = "trial_days", nullable = false)
	private int trialDays;

	@Column(nullable = false)
	private boolean active = true;

	protected Plan() {
	}

	public Plan(String name, String code, String description, PricingModel pricingModel,
			PlanInterval billingInterval, BigDecimal amountMinor, String currency, int trialDays) {
		this.name = name;
		this.code = code;
		this.description = description;
		this.pricingModel = pricingModel;
		this.billingInterval = billingInterval;
		this.amountMinor = MoneyUtils.minorUnits(amountMinor);
		this.currency = currency;
		this.trialDays = trialDays;
	}

	public String getName() {
		return name;
	}

	public String getCode() {
		return code;
	}

	public String getDescription() {
		return description;
	}

	public PricingModel getPricingModel() {
		return pricingModel;
	}

	public PlanInterval getBillingInterval() {
		return billingInterval;
	}

	public BigDecimal getAmountMinor() {
		return amountMinor;
	}

	public String getCurrency() {
		return currency;
	}

	public int getTrialDays() {
		return trialDays;
	}

	public boolean isActive() {
		return active;
	}

	public void update(String name, String code, String description, PricingModel pricingModel,
			PlanInterval billingInterval, BigDecimal amountMinor, String currency, int trialDays) {
		this.name = name;
		this.code = code;
		this.description = description;
		this.pricingModel = pricingModel;
		this.billingInterval = billingInterval;
		this.amountMinor = MoneyUtils.minorUnits(amountMinor);
		this.currency = currency;
		this.trialDays = trialDays;
	}

	public void setActive(boolean active) {
		this.active = active;
	}
}
