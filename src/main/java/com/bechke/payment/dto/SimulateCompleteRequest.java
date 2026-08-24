package com.bechke.payment.dto;

import jakarta.validation.constraints.Pattern;
import lombok.Data;

@Data
public class SimulateCompleteRequest {

    @Pattern(regexp = "SUCCESS|FAILURE", message = "outcome must be SUCCESS or FAILURE")
    private String outcome = "SUCCESS";
}
