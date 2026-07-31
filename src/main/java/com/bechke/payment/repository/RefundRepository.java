package com.bechke.payment.repository;

import com.bechke.payment.entity.RefundEntity;
import com.bechke.payment.entity.RefundStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface RefundRepository extends JpaRepository<RefundEntity, Long> {

    Optional<RefundEntity> findByRazorpayRefundId(String razorpayRefundId);

    List<RefundEntity> findByTransactionId(Long transactionId);

    List<RefundEntity> findByStatus(RefundStatus status);
}
