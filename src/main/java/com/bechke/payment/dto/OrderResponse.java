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

    /**
     * True when no live Razorpay credentials are configured (razorpay.simulation-enabled).
     * orderId is a local order_sim_* id in that case — the client must skip the native
     * Checkout SDK and call POST /payments/simulate/{orderId}/complete instead of the
     * real verify endpoint.
     */
    private boolean simulated;
}
