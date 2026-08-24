package com.bechke.payment.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "payment_transactions",
       indexes = {
           @Index(name = "idx_tx_user",   columnList = "user_id"),
           @Index(name = "idx_tx_status", columnList = "status")
       })
@Data @NoArgsConstructor @AllArgsConstructor @Builder
public class PaymentTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Keycloak sub of the paying user */
    @Column(name = "user_id", nullable = false)
    private String userId;

    /**
     * Set only when this is a SUBSCRIPTION_UPGRADE for an organization's plan
     * rather than the paying user's own personal plan. Null means personal.
     */
    @Column(name = "organization_id")
    private String organizationId;

    /** Cached at order creation — needed when publishing Kafka events later */
    @Column(name = "user_email")
    private String userEmail;

    @Column(name = "user_name")
    private String userName;

    @Column(name = "razorpay_order_id", nullable = false, unique = true)
    private String razorpayOrderId;

    @Column(name = "razorpay_payment_id")
    private String razorpayPaymentId;

    @Column(name = "razorpay_signature", length = 512)
    private String razorpaySignature;

    /** SUBSCRIPTION_UPGRADE or LISTING_BOOST */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PaymentPurpose purpose;

    /** planId (Long as String) when SUBSCRIPTION_UPGRADE; listingId when LISTING_BOOST */
    @Column(name = "entity_id")
    private String entityId;

    /**
     * Purchased boost length in days (3/7/30). Set when purpose=LISTING_BOOST,
     * or when purpose=SUBSCRIPTION_UPGRADE and addonBoostListingId is also set
     * (a boost bought as an add-on alongside a plan purchase, one payment).
     */
    @Column(name = "boost_duration_days")
    private Integer boostDurationDays;

    /**
     * Set only when purpose=SUBSCRIPTION_UPGRADE and the buyer also chose to
     * boost this listing in the same purchase. entityId keeps meaning "planId"
     * for these transactions — this is the add-on's listing, kept separate.
     */
    @Column(name = "addon_boost_listing_id")
    private String addonBoostListingId;

    @Column(name = "amount_paise", nullable = false)
    private Long amountPaise;

    @Column(nullable = false)
    @Builder.Default
    private String currency = "INR";

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private TransactionStatus status = TransactionStatus.CREATED;

    @Column(name = "failure_reason", columnDefinition = "TEXT")
    private String failureReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    void prePersist() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    void preUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
