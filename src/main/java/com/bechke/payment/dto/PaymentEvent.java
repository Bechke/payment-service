package com.bechke.payment.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Kafka event published to topic "payment-events".
 *
 * Consumed by:
 *   - notification-service     (sends email + push for every event type)
 *   - search-listing-service   (activates the plan or boost slot on PAYMENT_CAPTURED —
 *                                see its PaymentEventConsumer)
 *
 * Event types:
 *   PAYMENT_CAPTURED        — payment succeeded
 *   PAYMENT_FAILED          — payment failed at Razorpay
 *   REFUND_INITIATED        — admin raised a refund
 *   REFUND_PROCESSED        — Razorpay confirmed the refund
 *   REFUND_REJECTED         — admin rejected the refund request (reason included)
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PaymentEvent {

    private String eventType;          // see javadoc above

    private String paymentId;          // Razorpay payment ID
    private String orderId;            // Razorpay order ID
    private String razorpayRefundId;   // set on REFUND_INITIATED / REFUND_PROCESSED

    private String sellerId;           // Keycloak sub
    private String sellerEmail;        // for email delivery
    private String sellerName;         // for personalised email body

    /**
     * Set only when purpose=SUBSCRIPTION_UPGRADE targets an organization's plan
     * rather than sellerId's own personal plan. Null means personal.
     */
    private String organizationId;

    /** SUBSCRIPTION_UPGRADE or LISTING_BOOST */
    private String purpose;

    private String planId;             // set when purpose = SUBSCRIPTION_UPGRADE
    private String listingId;          // set when purpose = LISTING_BOOST

    /** Purchased boost length in days (3/7/30) — set only when purpose = LISTING_BOOST. */
    private Integer boostDurationDays;

    private Long   amount;             // in paise
    private String currency;

    /** Populated only for REFUND_REJECTED — must be present in the email body */
    private String rejectionReason;

    private String transactionRef;     // internal payment_transactions.id
}
