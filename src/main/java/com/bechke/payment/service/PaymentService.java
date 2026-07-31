package com.bechke.payment.service;

import com.bechke.payment.dto.*;
import com.bechke.payment.entity.*;
import com.bechke.payment.exception.InvalidStateException;
import com.bechke.payment.exception.PaymentException;
import com.bechke.payment.exception.PaymentVerificationException;
import com.bechke.payment.exception.ResourceNotFoundException;
import com.bechke.payment.kafka.PaymentEventPublisher;
import com.bechke.payment.repository.PaymentTransactionRepository;
import com.bechke.payment.repository.RefundRepository;
import com.bechke.payment.repository.UserSubscriptionRepository;
import com.razorpay.RazorpayClient;
import com.razorpay.RazorpayException;
import com.razorpay.Utils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentService {

    private final RazorpayClient razorpayClient;
    private final PaymentTransactionRepository txRepository;
    private final RefundRepository refundRepository;
    private final UserSubscriptionRepository subscriptionRepository;
    private final PaymentEventPublisher eventPublisher;

    @Value("${razorpay.key-id}")
    private String razorpayKeyId;

    @Value("${razorpay.key-secret}")
    private String razorpayKeySecret;

    // ─── Create Order ─────────────────────────────────────────────────────────────

    /**
     * Step 1 in the payment flow.
     * Creates a Razorpay order and persists a transaction record with status=CREATED.
     * The returned orderId + keyId is passed to the mobile Razorpay Checkout SDK.
     */
    @Transactional
    public OrderResponse createOrder(OrderRequest req, String userId) {
        try {
            JSONObject orderReq = new JSONObject();
            orderReq.put("amount", req.getAmountPaise());
            orderReq.put("currency", "INR");
            orderReq.put("receipt", "rcpt_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16));
            orderReq.put("notes", new JSONObject()
                    .put("userId", userId)
                    .put("purpose", req.getPurpose().name())
                    .put("entityId", req.getEntityId()));

            com.razorpay.Order razorOrder = razorpayClient.orders.create(orderReq);
            String razorOrderId = razorOrder.get("id");

            // Persist transaction — cache email + name so we can include them in Kafka events
            // even when the webhook fires after the session has ended.
            PaymentTransaction tx = PaymentTransaction.builder()
                    .userId(userId)
                    .userEmail(req.getUserEmail())
                    .userName(req.getUserName())
                    .razorpayOrderId(razorOrderId)
                    .purpose(req.getPurpose())
                    .entityId(req.getEntityId())
                    .amountPaise(req.getAmountPaise())
                    .currency("INR")
                    .status(TransactionStatus.CREATED)
                    .build();

            txRepository.save(tx);
            log.info("Created Razorpay order {} for user {} purpose={}", razorOrderId, userId, req.getPurpose());

            return OrderResponse.builder()
                    .orderId(razorOrderId)
                    .keyId(razorpayKeyId)
                    .amountPaise(req.getAmountPaise())
                    .currency("INR")
                    .transactionRef(tx.getId().toString())
                    .build();

        } catch (RazorpayException e) {
            log.error("Razorpay order creation failed: {}", e.getMessage(), e);
            throw new PaymentException("Failed to create payment order: " + e.getMessage(), e);
        }
    }

    // ─── Verify Payment ───────────────────────────────────────────────────────────

    /**
     * Step 3 in the payment flow (called after mobile Razorpay SDK returns success).
     * Verifies HMAC-SHA256 signature, marks transaction CAPTURED, and publishes
     * PAYMENT_CAPTURED to Kafka.
     *
     * This is idempotent — if the transaction is already CAPTURED (webhook fired first),
     * the event is NOT re-published to avoid duplicate activations.
     */
    @Transactional
    public void verifyPayment(VerifyRequest req, String userId) {
        // Signature format: HMAC-SHA256 of "<orderId>|<paymentId>" using key_secret
        try {
            String generated = Utils.getHash(
                    req.getRazorpayOrderId() + "|" + req.getRazorpayPaymentId(),
                    razorpayKeySecret
            );
            if (!generated.equals(req.getRazorpaySignature())) {
                throw new PaymentVerificationException("Payment signature is invalid");
            }
        } catch (RazorpayException e) {
            throw new PaymentVerificationException("Could not compute payment signature: " + e.getMessage());
        }

        PaymentTransaction tx = txRepository.findByRazorpayOrderId(req.getRazorpayOrderId())
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + req.getRazorpayOrderId()));

        // Idempotency guard — webhook may have already captured it
        if (tx.getStatus() == TransactionStatus.CAPTURED) {
            log.info("Order {} already captured (webhook beat us). Skipping re-publish.", req.getRazorpayOrderId());
            return;
        }

        tx.setRazorpayPaymentId(req.getRazorpayPaymentId());
        tx.setRazorpaySignature(req.getRazorpaySignature());
        tx.setStatus(TransactionStatus.CAPTURED);
        txRepository.save(tx);

        log.info("Payment verified for order {} by user {}", req.getRazorpayOrderId(), userId);
        eventPublisher.publishTransactionEvent(tx, "PAYMENT_CAPTURED");
    }

    // ─── Initiate Refund ──────────────────────────────────────────────────────────

    /**
     * Admin initiates a refund via Razorpay.
     * Only CAPTURED transactions can be refunded.
     * Supports partial refunds (amountPaise ≤ original amount).
     */
    @Transactional
    public RefundResponse initiateRefund(String razorpayPaymentId, RefundRequest req, String adminId) {
        PaymentTransaction tx = txRepository.findByRazorpayPaymentId(razorpayPaymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found: " + razorpayPaymentId));

        if (tx.getStatus() != TransactionStatus.CAPTURED) {
            throw new InvalidStateException(
                    "Only CAPTURED payments can be refunded. Current status: " + tx.getStatus());
        }

        if (req.getAmountPaise() > tx.getAmountPaise()) {
            throw new InvalidStateException(
                    "Refund amount (" + req.getAmountPaise() + " paise) exceeds original payment ("
                            + tx.getAmountPaise() + " paise)");
        }

        try {
            JSONObject refundReq = new JSONObject();
            refundReq.put("amount", req.getAmountPaise());
            refundReq.put("speed", "normal"); // "normal" (5-7 days) or "optimum"
            refundReq.put("notes", new JSONObject().put("reason", req.getReason()));

            com.razorpay.Refund razorRefund = razorpayClient.payments.refund(razorpayPaymentId, refundReq);

            RefundEntity refund = RefundEntity.builder()
                    .transaction(tx)
                    .razorpayRefundId(razorRefund.get("id"))
                    .amountPaise(req.getAmountPaise())
                    .reason(req.getReason())
                    .status(RefundStatus.INITIATED)
                    .requestedBy(adminId)
                    .build();
            refundRepository.save(refund);

            tx.setStatus(TransactionStatus.REFUND_INITIATED);
            txRepository.save(tx);

            log.info("Refund {} initiated for payment {} by admin {}", razorRefund.get("id"), razorpayPaymentId, adminId);
            eventPublisher.publishRefundInitiated(refund);

            return toRefundResponse(refund);

        } catch (RazorpayException e) {
            log.error("Razorpay refund creation failed for payment {}: {}", razorpayPaymentId, e.getMessage(), e);
            throw new PaymentException("Failed to initiate refund: " + e.getMessage(), e);
        }
    }

    // ─── Reject Refund ────────────────────────────────────────────────────────────

    /**
     * Admin rejects a refund request with a mandatory reason.
     * The rejection reason is sent to the seller via email through notification-service.
     */
    @Transactional
    public void rejectRefund(Long refundId, RejectRefundRequest req, String adminId) {
        RefundEntity refund = refundRepository.findById(refundId)
                .orElseThrow(() -> new ResourceNotFoundException("Refund not found: " + refundId));

        if (refund.getStatus() != RefundStatus.INITIATED) {
            throw new InvalidStateException(
                    "Only INITIATED refunds can be rejected. Current status: " + refund.getStatus());
        }

        refund.setStatus(RefundStatus.REJECTED);
        refund.setRejectionReason(req.getRejectionReason());
        refundRepository.save(refund);

        // Restore transaction status to CAPTURED so a future refund can still be raised
        PaymentTransaction tx = refund.getTransaction();
        tx.setStatus(TransactionStatus.CAPTURED);
        txRepository.save(tx);

        log.info("Refund {} rejected by admin {} — reason: {}", refundId, adminId, req.getRejectionReason());
        eventPublisher.publishRefundRejected(refund, req.getRejectionReason());
    }

    // ─── Queries ──────────────────────────────────────────────────────────────────

    public List<PaymentTransaction> getTransactionsForUser(String userId) {
        return txRepository.findByUserIdOrderByCreatedAtDesc(userId);
    }

    public PaymentTransaction getTransaction(Long id) {
        return txRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Transaction not found: " + id));
    }

    public List<RefundEntity> getRefundsForTransaction(Long transactionId) {
        return refundRepository.findByTransactionId(transactionId);
    }

    // ─── Helper ───────────────────────────────────────────────────────────────────

    private RefundResponse toRefundResponse(RefundEntity r) {
        return RefundResponse.builder()
                .id(r.getId())
                .razorpayRefundId(r.getRazorpayRefundId())
                .amountPaise(r.getAmountPaise())
                .reason(r.getReason())
                .status(r.getStatus())
                .rejectionReason(r.getRejectionReason())
                .createdAt(r.getCreatedAt())
                .build();
    }
}
