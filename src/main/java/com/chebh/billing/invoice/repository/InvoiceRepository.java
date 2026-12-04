package com.chebh.billing.invoice.repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.chebh.billing.invoice.domain.Invoice;
import com.chebh.billing.invoice.domain.InvoiceStatus;

public interface InvoiceRepository extends JpaRepository<Invoice, UUID> {

	List<Invoice> findAllBySubscriptionIdOrderByCreatedAtDesc(UUID subscriptionId);

	List<Invoice> findAllByStatus(InvoiceStatus status);

	boolean existsByStatusAndDueAtBefore(InvoiceStatus status, OffsetDateTime dueAt);
}
