package com.bechke.payment.service;

import com.bechke.payment.entity.RefundEntity;
import com.bechke.payment.entity.RefundStatus;
import com.bechke.payment.entity.TransactionStatus;
import com.bechke.payment.kafka.PaymentEventPublisher;
import com.bechke.payment.repository.PaymentTransactionRepository;
import com.bechke.payment.repository.RefundRepository;
import com.razorpay.Utils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class WebhookService {

    private final PaymentTransactionRepository txRepository;
    private final RefundRepository refundRepository;
    private final PaymentEventPublisher eventPublisher;

    @Value("${razorpay.webhook-secret}")
    private String webhookSecret;

    // ─── Entry point ─────────────────────────────────────────────────────────────

    /**
     * Called by the WebhookController for every incoming Razorpay webhook.
     *
     * Returns true if the signature is valid and the event was processed,
     * false if the signature check fails (controller returns 400).
     */
    @Transactional
    public boolean handleWebhook(String payload, String signature) {
        // 1. Verify HMAC-SHA256 signature
        try {
            boolean valid = Utils.verifyWebhookSignature(payload, signature, webhookSecret);
            if (!valid) {
                log.warn("Razorpay webhook signature verification failed");
                return false;
            }
        } catch (Exception e) {
            log.error("Webhook signature check threw an exception: {}", e.getMessage(), e);
            return false;
        }

        // 2. Dispatch by event type
        JSONObject body = new JSONObject(payload);
        String eventType = body.getString("event");
        log.info("Received Razorpay webhook event: {}", eventType);

        switch (eventType) {
            case "payment.captured"  -> handlePaymentCaptured(body);
            case "payment.failed"    -> handlePaymentFailed(body);
            case "refund.processed"  -> handleRefundProcessed(body);
            // subscription webhook events can be added here later
            default -> log.debug("No handler for webhook event type: {}", eventType);
        }

        return true;
    }

    // ─── Event handlers ───────────────────────────────────────────────────────────

    /**
     * payment.captured — Razorpay confirmed the payment was captured.
     *
     * This is the authoritative confirmation (fires even if the mobile app crashed).
     * Idempotent: skips re-processing if already CAPTURED.
     */
    private void handlePaymentCaptured(JSONObject body) {
        JSONObject entity = extractPaymentEntity(body);
        String orderId   = entity.getString("order_id");
        String paymentId = entity.getString("id");

        txRepository.findByRazorpayOrderId(orderId).ifPresentOrElse(tx -> {
            if (tx.getStatus() == TransactionStatus.CAPTURED) {
                log.info("Webhook: order {} already CAPTURED — skipping (idempotent)", orderId);
                return;
            }
            tx.setRazorpayPaymentId(paymentId);
            tx.setStatus(TransactionStatus.CAPTURED);
            txRepository.save(tx);

            log.info("Webhook: order {} marked CAPTURED", orderId);
            eventPublisher.publishTransactionEvent(tx, "PAYMENT_CAPTURED");

        }, () -> log.warn("Webhook: received payment.captured for unknown order {}", orderId));
    }

    /**
     * payment.failed — Razorpay rejected or failed the payment.
     */
    private void handlePaymentFailed(JSONObject body) {
        JSONObject entity    = extractPaymentEntity(body);
        String orderId       = entity.getString("order_id");
        String errorDesc     = entity.optString("error_description", "Payment failed");

        txRepository.findByRazorpayOrderId(orderId).ifPresentOrElse(tx -> {
            // Don't overwrite a CAPTURED status (edge case: duplicate webhook)
            if (tx.getStatus() == TransactionStatus.CAPTURED) {
                log.warn("Webhook: payment.failed received but order {} is already CAPTURED — ignoring", orderId);
                return;
            }
            tx.setStatus(TransactionStatus.FAILED);
            tx.setFailureReason(errorDesc);
            txRepository.save(tx);

            log.info("Webhook: order {} marked FAILED — {}", orderId, errorDesc);
            eventPublisher.publishTransactionEvent(tx, "PAYMENT_FAILED");

        }, () -> log.warn("Webhook: received payment.failed for unknown order {}", orderId));
    }

    /**
     * refund.processed — Razorpay confirmed the refund has been credited back.
     *
     * Finds the refund record by Razorpay refund ID and marks it PROCESSED.
     */
    private void handleRefundProcessed(JSONObject body) {
        JSONObject entity = body
                .getJSONObject("payload")
                .getJSONObject("refund")
                .getJSONObject("entity");

        String razorpayRefundId = entity.getString("id");

        refundRepository.findByRazorpayRefundId(razorpayRefundId).ifPresentOrElse(refund -> {
            if (refund.getStatus() == RefundStatus.PROCESSED) {
                log.info("Webhook: refund {} already PROCESSED — skipping", razorpayRefundId);
                return;
            }
            refund.setStatus(RefundStatus.PROCESSED);
            refundRepository.save(refund);

            // Update parent transaction status
            refund.getTransaction().setStatus(TransactionStatus.REFUNDED);
            txRepository.save(refund.getTransaction());

            log.info("Webhook: refund {} marked PROCESSED", razorpayRefundId);
            eventPublisher.publishRefundProcessed(refund);

        }, () -> log.warn("Webhook: received refund.processed for unknown refund id {}", razorpayRefundId));
    }

    // ─── Helpers ─────────────────────────────────────────────────────────────────

    private JSONObject extractPaymentEntity(JSONObject body) {
        return body
                .getJSONObject("payload")
                .getJSONObject("payment")
                .getJSONObject("entity");
    }
}
