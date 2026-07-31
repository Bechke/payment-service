package com.bechke.payment.controller;

import com.bechke.payment.service.WebhookService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Receives Razorpay webhook events.
 *
 * Security:
 *   - No JWT auth (Razorpay cannot send a Keycloak token).
 *   - Security is provided by HMAC-SHA256 signature verification inside WebhookService.
 *   - This endpoint is explicitly permitted in SecurityConfig.
 *
 * Razorpay expects an HTTP 200 response within a few seconds; any other status code
 * or timeout causes Razorpay to retry the webhook (up to 24h, exponential back-off).
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/payments")
@RequiredArgsConstructor
@Tag(name = "Webhook", description = "Razorpay webhook receiver — no JWT auth, HMAC-verified")
public class WebhookController {

    private final WebhookService webhookService;

    /**
     * POST /api/v1/payments/webhook
     *
     * Razorpay delivers events here:
     *   - payment.captured  → mark CAPTURED, publish PAYMENT_CAPTURED
     *   - payment.failed    → mark FAILED, publish PAYMENT_FAILED
     *   - refund.processed  → mark refund PROCESSED, publish REFUND_PROCESSED
     *
     * IMPORTANT: The raw request body must be used for signature verification.
     * Using @RequestBody String (not a parsed DTO) ensures the exact bytes are available.
     */
    @PostMapping("/webhook")
    @Operation(summary = "Razorpay webhook endpoint (no JWT auth, HMAC signature-verified)")
    public ResponseEntity<Void> handleWebhook(
            @RequestBody String payload,
            @RequestHeader("X-Razorpay-Signature") String signature) {

        log.debug("Received Razorpay webhook, signature present: {}", signature != null);

        boolean processed = webhookService.handleWebhook(payload, signature);

        if (!processed) {
            // Invalid signature — return 400 to indicate we rejected it
            return ResponseEntity.badRequest().build();
        }

        // Always return 200 so Razorpay does not retry
        return ResponseEntity.ok().build();
    }
}
