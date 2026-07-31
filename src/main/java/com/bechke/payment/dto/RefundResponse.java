package com.bechke.payment.dto;

import com.bechke.payment.entity.RefundStatus;
import lombok.Builder;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@Builder
public class RefundResponse {
    private Long          id;
    private String        razorpayRefundId;
    private long          amountPaise;
    private String        reason;
    private RefundStatus  status;
    private String        rejectionReason;
    private LocalDateTime createdAt;
}
