package com.chebh.billing.invoice.repository;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.chebh.billing.invoice.domain.InvoiceLine;

public interface InvoiceLineRepository extends JpaRepository<InvoiceLine, UUID> {

	List<InvoiceLine> findAllByInvoiceIdOrderByCreatedAtAsc(UUID invoiceId);
}
