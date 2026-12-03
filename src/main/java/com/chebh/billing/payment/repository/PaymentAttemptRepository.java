package com.chebh.billing.payment.repository;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.chebh.billing.payment.domain.PaymentAttempt;

public interface PaymentAttemptRepository extends JpaRepository<PaymentAttempt, UUID> {

	List<PaymentAttempt> findAllByInvoiceIdOrderByAttemptedAtDesc(UUID invoiceId);

	long countByInvoiceId(UUID invoiceId);
}
