package com.bechke.payment.dto;

import com.bechke.payment.entity.PaymentPurpose;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class OrderRequest {

    @NotNull(message = "purpose is required")
    private PaymentPurpose purpose;  // SUBSCRIPTION_UPGRADE | LISTING_BOOST

    /**
     * planId (as string) for SUBSCRIPTION_UPGRADE,
     * listingId for LISTING_BOOST.
     */
    @NotBlank(message = "entityId is required")
    private String entityId;

    /**
     * One of 3, 7, 30 (days) — the price is looked up server-side from this,
     * never client-supplied. Required when purpose=LISTING_BOOST. Also used,
     * together with addonBoostListingId below, when purpose=SUBSCRIPTION_UPGRADE
     * and the buyer chose to boost a listing as an add-on to the plan purchase.
     */
    private Integer boostDurationDays;

    /**
     * Client-supplied for SUBSCRIPTION_UPGRADE. Ignored for LISTING_BOOST, where
     * the server resolves the price from boostDurationDays instead — a boost
     * can't be bought for an arbitrary/token amount.
     */
    @Min(value = 100, message = "amount must be at least 1 INR (100 paise)")
    private long amountPaise;

    /** Seller's email — cached on the transaction for event publishing */
    @NotBlank(message = "userEmail is required")
    private String userEmail;

    /** Seller's display name — used in personalised notification emails */
    @NotBlank(message = "userName is required")
    private String userName;

    /**
     * Set only when purpose=SUBSCRIPTION_UPGRADE and the buyer is upgrading their
     * organization's plan rather than their own personal plan. Null means personal.
     */
    private String organizationId;

    /**
     * Optional add-on, purpose=SUBSCRIPTION_UPGRADE only: also boost this listing
     * in the same payment (one order, one checkout) — the plan and the boost
     * activate together off the single PAYMENT_CAPTURED event. Pair with
     * boostDurationDays above; the server adds that duration's fixed boost price
     * on top of amountPaise. Ignored for purpose=LISTING_BOOST.
     */
    private String addonBoostListingId;
}
