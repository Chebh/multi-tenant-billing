package com.chebh.billing.subscription.domain;

import java.util.UUID;

import org.hibernate.annotations.SQLRestriction;

import com.chebh.billing.shared.domain.BaseEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity
@Table(name = "subscription_items")
@SQLRestriction("deleted = false")
public class SubscriptionItem extends BaseEntity {

	@Column(name = "subscription_id", nullable = false)
	private UUID subscriptionId;

	@Column(name = "plan_id", nullable = false)
	private UUID planId;

	@Column(nullable = false)
	private int quantity;

	protected SubscriptionItem() {
	}

	public SubscriptionItem(UUID subscriptionId, UUID planId, int quantity) {
		this.subscriptionId = subscriptionId;
		this.planId = planId;
		this.quantity = quantity;
	}

	public UUID getSubscriptionId() {
		return subscriptionId;
	}

	public UUID getPlanId() {
		return planId;
	}

	public int getQuantity() {
		return quantity;
	}

	public void changePlan(UUID planId, int quantity) {
		this.planId = planId;
		this.quantity = quantity;
	}

	public void updateQuantity(int quantity) {
		this.quantity = quantity;
	}
}
