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
import com.bechke.payment.repository.SubscriptionPlanRepository;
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
    private final SubscriptionPlanRepository planRepository;
    private final PaymentEventPublisher eventPublisher;

    @Value("${razorpay.key-id}")
    private String razorpayKeyId;

    @Value("${razorpay.key-secret}")
    private String razorpayKeySecret;

    /** No live Razorpay credentials configured — see application.yml for details. */
    @Value("${razorpay.simulation-enabled}")
    private boolean simulationEnabled;

    private static final String SIMULATED_ORDER_PREFIX  = "order_sim_";
    private static final String SIMULATED_PAYMENT_PREFIX = "pay_sim_";
    private static final String SIMULATED_REFUND_PREFIX  = "rfnd_sim_";

    /**
     * Fixed prices for a listing boost (featured-slot placement), by chosen
     * duration in days. Not client-settable: OrderRequest.amountPaise is
     * ignored for LISTING_BOOST so a caller can't buy a boost for an
     * arbitrary/token amount — the server looks up the price for whichever
     * duration was requested. search-listing-service's PaymentEventConsumer
     * sets boostedUntil from this same duration (carried on PaymentEvent).
     */
    private static final java.util.Map<Integer, Long> BOOST_PRICE_PAISE_BY_DAYS = java.util.Map.of(
            3,  9_900L,   // ₹99  / 3 days
            7,  19_900L,  // ₹199 / 1 week
            30, 59_900L   // ₹599 / 1 month
    );

    /** Resolves the amount actually charged for a boost, validating the requested duration. */
    private long resolveBoostAmountPaise(Integer boostDurationDays) {
        Long price = boostDurationDays != null ? BOOST_PRICE_PAISE_BY_DAYS.get(boostDurationDays) : null;
        if (price == null) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST,
                    "boostDurationDays must be one of " + BOOST_PRICE_PAISE_BY_DAYS.keySet());
        }
        return price;
    }

    // ─── Create Order ─────────────────────────────────────────────────────────────

    /**
     * Step 1 in the payment flow.
     * Creates a Razorpay order and persists a transaction record with status=CREATED.
     * The returned orderId + keyId is passed to the mobile Razorpay Checkout SDK.
     *
     * In simulation mode (no live credentials), the real Orders API call is skipped
     * and a local order_sim_* id is issued instead — the mobile client is told via
     * OrderResponse.simulated and completes the flow through simulateComplete()
     * rather than the native Checkout SDK.
     */
    @Transactional
    public OrderResponse createOrder(OrderRequest req, String userId) {
        boolean isBoost = req.getPurpose() == PaymentPurpose.LISTING_BOOST;
        boolean hasAddonBoost = req.getPurpose() == PaymentPurpose.SUBSCRIPTION_UPGRADE
                && req.getAddonBoostListingId() != null && !req.getAddonBoostListingId().isBlank();

        long amountPaise;
        if (isBoost) {
            amountPaise = resolveBoostAmountPaise(req.getBoostDurationDays());
        } else if (hasAddonBoost) {
            // Plan price (client-supplied, same as any SUBSCRIPTION_UPGRADE) + the
            // add-on boost's fixed price for the chosen duration, in one payment.
            amountPaise = req.getAmountPaise() + resolveBoostAmountPaise(req.getBoostDurationDays());
        } else {
            amountPaise = req.getAmountPaise();
        }

        String razorOrderId;

        if (simulationEnabled) {
            razorOrderId = SIMULATED_ORDER_PREFIX + UUID.randomUUID().toString().replace("-", "");
            log.info("[SIMULATION] Created local order {} for user {} purpose={} (no live Razorpay credentials)",
                    razorOrderId, userId, req.getPurpose());
        } else {
            try {
                JSONObject orderReq = new JSONObject();
                orderReq.put("amount", amountPaise);
                orderReq.put("currency", "INR");
                orderReq.put("receipt", "rcpt_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16));
                JSONObject notes = new JSONObject()
                        .put("userId", userId)
                        .put("purpose", req.getPurpose().name())
                        .put("entityId", req.getEntityId());
                if (hasAddonBoost) {
                    notes.put("addonBoostListingId", req.getAddonBoostListingId())
                         .put("boostDurationDays", req.getBoostDurationDays());
                }
                orderReq.put("notes", notes);

                com.razorpay.Order razorOrder = razorpayClient.orders.create(orderReq);
                razorOrderId = razorOrder.get("id");
                log.info("Created Razorpay order {} for user {} purpose={}", razorOrderId, userId, req.getPurpose());
            } catch (RazorpayException e) {
                log.error("Razorpay order creation failed: {}", e.getMessage(), e);
                throw new PaymentException("Failed to create payment order: " + e.getMessage(), e);
            }
        }

        // Persist transaction — cache email + name so we can include them in Kafka events
        // even when the webhook fires after the session has ended.
        PaymentTransaction tx = PaymentTransaction.builder()
                .userId(userId)
                .organizationId(req.getOrganizationId())
                .userEmail(req.getUserEmail())
                .userName(req.getUserName())
                .razorpayOrderId(razorOrderId)
                .purpose(req.getPurpose())
                .entityId(req.getEntityId())
                .boostDurationDays((isBoost || hasAddonBoost) ? req.getBoostDurationDays() : null)
                .addonBoostListingId(hasAddonBoost ? req.getAddonBoostListingId() : null)
                .amountPaise(amountPaise)
                .currency("INR")
                .status(TransactionStatus.CREATED)
                .build();

        txRepository.save(tx);

        return OrderResponse.builder()
                .orderId(razorOrderId)
                .keyId(razorpayKeyId)
                .amountPaise(amountPaise)
                .currency("INR")
                .transactionRef(tx.getId().toString())
                .simulated(simulationEnabled)
                .build();
    }

    // ─── Simulate Payment Completion (dev/test only) ───────────────────────────────

    /**
     * Completes a simulated order without a real Razorpay checkout or webhook.
     * Only reachable when simulation mode is on and only for orders created by
     * createOrder() in that mode — there is no real payment to verify here, so
     * this must never be wired up for real orders.
     */
    @Transactional
    public void simulateComplete(String orderId, String outcome, String userId) {
        if (!simulationEnabled) {
            throw new InvalidStateException(
                    "Payment simulation is disabled — complete the real Razorpay checkout instead.");
        }
        if (orderId == null || !orderId.startsWith(SIMULATED_ORDER_PREFIX)) {
            throw new InvalidStateException("Not a simulated order: " + orderId);
        }

        PaymentTransaction tx = txRepository.findByRazorpayOrderId(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + orderId));

        // Scope to the caller — a simulated order still shouldn't be completable by
        // anyone who merely guesses/observes its id.
        if (!tx.getUserId().equals(userId)) {
            throw new ResourceNotFoundException("Order not found: " + orderId);
        }

        if (tx.getStatus() != TransactionStatus.CREATED) {
            log.info("Simulated order {} already resolved (status={}); skipping.", orderId, tx.getStatus());
            return;
        }

        if ("FAILURE".equals(outcome)) {
            tx.setStatus(TransactionStatus.FAILED);
            txRepository.save(tx);
            log.info("[SIMULATION] Payment failed for order {} (user-chosen outcome)", orderId);
            eventPublisher.publishTransactionEvent(tx, "PAYMENT_FAILED");
            return;
        }

        tx.setRazorpayPaymentId(SIMULATED_PAYMENT_PREFIX + UUID.randomUUID().toString().replace("-", ""));
        tx.setRazorpaySignature("simulated");
        tx.setStatus(TransactionStatus.CAPTURED);
        txRepository.save(tx);

        log.info("[SIMULATION] Payment captured for order {} by user {}", orderId, userId);
        eventPublisher.publishTransactionEvent(tx, "PAYMENT_CAPTURED");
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

        String razorpayRefundId;

        if (simulationEnabled) {
            razorpayRefundId = SIMULATED_REFUND_PREFIX + UUID.randomUUID().toString().replace("-", "");
            log.info("[SIMULATION] Created local refund {} for payment {} (no live Razorpay credentials)",
                    razorpayRefundId, razorpayPaymentId);
        } else {
            try {
                JSONObject refundReq = new JSONObject();
                refundReq.put("amount", req.getAmountPaise());
                refundReq.put("speed", "normal"); // "normal" (5-7 days) or "optimum"
                refundReq.put("notes", new JSONObject().put("reason", req.getReason()));

                com.razorpay.Refund razorRefund = razorpayClient.payments.refund(razorpayPaymentId, refundReq);
                razorpayRefundId = razorRefund.get("id");
            } catch (RazorpayException e) {
                log.error("Razorpay refund creation failed for payment {}: {}", razorpayPaymentId, e.getMessage(), e);
                throw new PaymentException("Failed to initiate refund: " + e.getMessage(), e);
            }
        }

        RefundEntity refund = RefundEntity.builder()
                .transaction(tx)
                .razorpayRefundId(razorpayRefundId)
                .amountPaise(req.getAmountPaise())
                .reason(req.getReason())
                .status(RefundStatus.INITIATED)
                .requestedBy(adminId)
                .build();
        refundRepository.save(refund);

        tx.setStatus(TransactionStatus.REFUND_INITIATED);
        txRepository.save(tx);

        log.info("Refund {} initiated for payment {} by admin {}", razorpayRefundId, razorpayPaymentId, adminId);
        eventPublisher.publishRefundInitiated(refund);

        return toRefundResponse(refund);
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

    /** Admin-web's refunds page — every transaction across all users, newest first. */
    public List<PaymentTransaction> getAllTransactions() {
        return txRepository.findAllByOrderByCreatedAtDesc();
    }

    /** Mobile's plan-upgrade screen — context is "PERSONAL" or "ORG". */
    public List<SubscriptionPlan> getActivePlans(String context) {
        return planRepository.findByActiveTrueAndContextOrderByPricePaiseAsc(context);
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
