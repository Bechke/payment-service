package com.bechke.payment.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "subscription_plans")
@Data @NoArgsConstructor @AllArgsConstructor @Builder
public class SubscriptionPlan {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;           // FREE | BASIC | PREMIUM

    /** PERSONAL | ORG — same tier names, different price/limit per context. */
    @Column(nullable = false)
    @Builder.Default
    private String context = "PERSONAL";

    @Column(name = "display_name", nullable = false)
    private String displayName;

    @Column(name = "razorpay_plan_id")
    private String razorpayPlanId; // populated after Razorpay plan creation

    @Column(name = "price_paise", nullable = false)
    private Long pricePaise;       // 0 / 49900 / 99900

    @Column(name = "listing_limit", nullable = false)
    private int listingLimit;

    @Column(name = "featured_slots", nullable = false)
    private int featuredSlots;

    @Column(name = "boost_enabled", nullable = false)
    private boolean boostEnabled;

    @Column(name = "duration_days", nullable = false)
    private int durationDays;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    void prePersist() {
        if (createdAt == null) createdAt = LocalDateTime.now();
    }
}
