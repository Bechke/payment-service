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

    @Min(value = 100, message = "amount must be at least 1 INR (100 paise)")
    private long amountPaise;

    /** Seller's email — cached on the transaction for event publishing */
    @NotBlank(message = "userEmail is required")
    private String userEmail;

    /** Seller's display name — used in personalised notification emails */
    @NotBlank(message = "userName is required")
    private String userName;
}
