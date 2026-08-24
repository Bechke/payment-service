package com.bechke.payment.repository;

import com.bechke.payment.entity.PaymentTransaction;
import com.bechke.payment.entity.TransactionStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PaymentTransactionRepository extends JpaRepository<PaymentTransaction, Long> {

    Optional<PaymentTransaction> findByRazorpayOrderId(String razorpayOrderId);

    Optional<PaymentTransaction> findByRazorpayPaymentId(String razorpayPaymentId);

    List<PaymentTransaction> findByUserIdOrderByCreatedAtDesc(String userId);

    List<PaymentTransaction> findByStatus(TransactionStatus status);

    /** Admin-web's refunds page — every transaction across all users. */
    List<PaymentTransaction> findAllByOrderByCreatedAtDesc();
}
