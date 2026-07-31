package com.bechke.payment.dto;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class OrderResponse {
    private String orderId;     // Razorpay order ID — passed to Checkout SDK
    private String keyId;       // Razorpay public key — needed by mobile SDK
    private long   amountPaise;
    private String currency;
    private String transactionRef; // internal DB id for reference
}
