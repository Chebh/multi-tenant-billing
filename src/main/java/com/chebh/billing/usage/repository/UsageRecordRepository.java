package com.chebh.billing.usage.repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.chebh.billing.usage.domain.UsageRecord;

public interface UsageRecordRepository extends JpaRepository<UsageRecord, UUID> {

	List<UsageRecord> findAllBySubscriptionIdAndInvoiceIdIsNullAndOccurredAtGreaterThanEqualAndOccurredAtLessThanOrderByOccurredAtAsc(
			UUID subscriptionId, OffsetDateTime periodStart, OffsetDateTime periodEnd);
}
