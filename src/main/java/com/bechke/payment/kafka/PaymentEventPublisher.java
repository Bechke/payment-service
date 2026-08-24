package com.bechke.payment.kafka;

import com.bechke.payment.dto.PaymentEvent;
import com.bechke.payment.entity.PaymentPurpose;
import com.bechke.payment.entity.PaymentTransaction;
import com.bechke.payment.entity.RefundEntity;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;

import java.util.concurrent.CompletableFuture;

@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentEventPublisher {

    private final KafkaTemplate<String, PaymentEvent> kafkaTemplate;

    private static final String TOPIC = "payment-events";

    // ─── Payment events ──────────────────────────────────────────────────────────

    /**
     * Publishes PAYMENT_CAPTURED or PAYMENT_FAILED.
     * Key = userId so all events for a user land on the same partition (ordered).
     */
    public void publishTransactionEvent(PaymentTransaction tx, String eventType) {
        boolean isSubscription = tx.getPurpose() == PaymentPurpose.SUBSCRIPTION_UPGRADE;

        // listingId/boostDurationDays carry the boost to apply either way: the
        // transaction's own purpose (LISTING_BOOST), or an add-on boost bought
        // alongside a plan purchase (SUBSCRIPTION_UPGRADE + addonBoostListingId).
        String listingId = isSubscription ? tx.getAddonBoostListingId() : tx.getEntityId();

        PaymentEvent event = PaymentEvent.builder()
                .eventType(eventType)
                .paymentId(tx.getRazorpayPaymentId())
                .orderId(tx.getRazorpayOrderId())
                .sellerId(tx.getUserId())
                .sellerEmail(tx.getUserEmail())
                .sellerName(tx.getUserName())
                .organizationId(tx.getOrganizationId())
                .purpose(tx.getPurpose() != null ? tx.getPurpose().name() : null)
                .planId(isSubscription ? tx.getEntityId() : null)
                .listingId(listingId)
                .boostDurationDays(listingId != null ? tx.getBoostDurationDays() : null)
                .amount(tx.getAmountPaise())
                .currency(tx.getCurrency())
                .transactionRef(tx.getId() != null ? tx.getId().toString() : null)
                .build();

        send(tx.getUserId(), event);
    }

    /**
     * Publishes REFUND_INITIATED when admin raises a refund via Razorpay.
     */
    public void publishRefundInitiated(RefundEntity refund) {
        PaymentTransaction tx = refund.getTransaction();
        PaymentEvent event = PaymentEvent.builder()
                .eventType("REFUND_INITIATED")
                .paymentId(tx.getRazorpayPaymentId())
                .orderId(tx.getRazorpayOrderId())
                .razorpayRefundId(refund.getRazorpayRefundId())
                .sellerId(tx.getUserId())
                .sellerEmail(tx.getUserEmail())
                .sellerName(tx.getUserName())
                .amount(refund.getAmountPaise())
                .currency(tx.getCurrency())
                .transactionRef(tx.getId() != null ? tx.getId().toString() : null)
                .build();

        send(tx.getUserId(), event);
    }

    /**
     * Publishes REFUND_PROCESSED when Razorpay webhook confirms the refund.
     */
    public void publishRefundProcessed(RefundEntity refund) {
        PaymentTransaction tx = refund.getTransaction();
        PaymentEvent event = PaymentEvent.builder()
                .eventType("REFUND_PROCESSED")
                .paymentId(tx.getRazorpayPaymentId())
                .orderId(tx.getRazorpayOrderId())
                .razorpayRefundId(refund.getRazorpayRefundId())
                .sellerId(tx.getUserId())
                .sellerEmail(tx.getUserEmail())
                .sellerName(tx.getUserName())
                .amount(refund.getAmountPaise())
                .currency(tx.getCurrency())
                .transactionRef(tx.getId() != null ? tx.getId().toString() : null)
                .build();

        send(tx.getUserId(), event);
    }

    /**
     * Publishes REFUND_REJECTED when admin rejects the refund request.
     * rejectionReason is mandatory — notification-service emails it to the seller.
     */
    public void publishRefundRejected(RefundEntity refund, String rejectionReason) {
        PaymentTransaction tx = refund.getTransaction();
        PaymentEvent event = PaymentEvent.builder()
                .eventType("REFUND_REJECTED")
                .paymentId(tx.getRazorpayPaymentId())
                .orderId(tx.getRazorpayOrderId())
                .razorpayRefundId(refund.getRazorpayRefundId())
                .sellerId(tx.getUserId())
                .sellerEmail(tx.getUserEmail())
                .sellerName(tx.getUserName())
                .amount(refund.getAmountPaise())
                .currency(tx.getCurrency())
                .rejectionReason(rejectionReason)
                .transactionRef(tx.getId() != null ? tx.getId().toString() : null)
                .build();

        send(tx.getUserId(), event);
    }

    // ─── Internal helper ─────────────────────────────────────────────────────────

    private void send(String key, PaymentEvent event) {
        CompletableFuture<SendResult<String, PaymentEvent>> future =
                kafkaTemplate.send(TOPIC, key, event);

        future.whenComplete((result, ex) -> {
            if (ex != null) {
                log.error("Failed to publish {} event to {}: {}", event.getEventType(), TOPIC, ex.getMessage());
            } else {
                log.info("Published {} event [key={}] to {}@partition-{}",
                        event.getEventType(), key, TOPIC,
                        result.getRecordMetadata().partition());
            }
        });
    }
}
