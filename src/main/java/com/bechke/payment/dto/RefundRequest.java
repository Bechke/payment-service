package com.bechke.payment.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class RefundRequest {

    @Min(value = 100, message = "refund amount must be at least 1 INR (100 paise)")
    private long amountPaise; // supports partial refunds

    @NotBlank(message = "reason is required")
    private String reason;
}
