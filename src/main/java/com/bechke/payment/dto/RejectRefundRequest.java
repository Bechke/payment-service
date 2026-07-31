package com.bechke.payment.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class RejectRefundRequest {

    @NotBlank(message = "rejectionReason is required")
    private String rejectionReason;
}
