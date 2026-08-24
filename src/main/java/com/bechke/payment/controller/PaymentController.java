package com.bechke.payment.controller;

import com.bechke.payment.dto.*;
import com.bechke.payment.entity.PaymentTransaction;
import com.bechke.payment.entity.RefundEntity;
import com.bechke.payment.entity.SubscriptionPlan;
import com.bechke.payment.service.PaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/payments")
@RequiredArgsConstructor
@Tag(name = "Payments", description = "Payment order creation, verification, and refund management")
@SecurityRequirement(name = "bearerAuth")
public class PaymentController {

    private final PaymentService paymentService;

    // ─── Order Creation ───────────────────────────────────────────────────────────

    /**
     * POST /api/v1/payments/orders
     *
     * Creates a Razorpay order for SUBSCRIPTION_UPGRADE or LISTING_BOOST.
     * Returns orderId + keyId for the mobile Razorpay Checkout SDK.
     */
    @PostMapping("/orders")
    @Operation(summary = "Create a Razorpay payment order")
    public ResponseEntity<OrderResponse> createOrder(
            @Valid @RequestBody OrderRequest req,
            @AuthenticationPrincipal Jwt jwt) {

        OrderResponse response = paymentService.createOrder(req, jwt.getSubject());
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    // ─── Payment Verification ─────────────────────────────────────────────────────

    /**
     * POST /api/v1/payments/verify
     *
     * Called by the mobile app after Razorpay Checkout returns success.
     * Verifies HMAC signature and marks the transaction as CAPTURED.
     * Also publishes PAYMENT_CAPTURED to Kafka if not already captured by webhook.
     */
    @PostMapping("/verify")
    @Operation(summary = "Verify payment signature after checkout")
    public ResponseEntity<Void> verifyPayment(
            @Valid @RequestBody VerifyRequest req,
            @AuthenticationPrincipal Jwt jwt) {

        paymentService.verifyPayment(req, jwt.getSubject());
        return ResponseEntity.ok().build();
    }

    // ─── Simulated Payment Completion (dev/test only) ─────────────────────────────

    /**
     * POST /api/v1/payments/simulate/{orderId}/complete
     *
     * Dev/test-only completion path for orders created while razorpay.simulation-enabled
     * is true (the default — see application.yml, no live Razorpay credentials needed).
     * Replaces the native Checkout SDK + webhook round-trip: the caller picks the
     * outcome directly. Returns 409 for a real (non-simulated) order or when
     * simulation mode is off, 404 if the order doesn't belong to the caller.
     */
    @PostMapping("/simulate/{orderId}/complete")
    @Operation(summary = "Complete a simulated payment — dev/test only, no live Razorpay credentials required")
    public ResponseEntity<Void> simulateComplete(
            @PathVariable String orderId,
            @Valid @RequestBody SimulateCompleteRequest req,
            @AuthenticationPrincipal Jwt jwt) {

        paymentService.simulateComplete(orderId, req.getOutcome(), jwt.getSubject());
        return ResponseEntity.ok().build();
    }

    // ─── Transaction Queries ──────────────────────────────────────────────────────

    /**
     * GET /api/v1/payments/my-transactions
     *
     * Returns all transactions for the authenticated user, newest first.
     */
    @GetMapping("/my-transactions")
    @Operation(summary = "Get all payment transactions for the current user")
    public ResponseEntity<List<PaymentTransaction>> myTransactions(
            @AuthenticationPrincipal Jwt jwt) {

        return ResponseEntity.ok(paymentService.getTransactionsForUser(jwt.getSubject()));
    }

    /**
     * GET /api/v1/payments/{transactionId}
     */
    @GetMapping("/{transactionId}")
    @Operation(summary = "Get a specific transaction by ID")
    public ResponseEntity<PaymentTransaction> getTransaction(
            @PathVariable Long transactionId,
            @AuthenticationPrincipal Jwt jwt) {

        return ResponseEntity.ok(paymentService.getTransaction(transactionId));
    }

    // ─── Plans ─────────────────────────────────────────────────────────────────────

    /**
     * GET /api/v1/payments/plans?context=PERSONAL|ORG
     *
     * Public (any authenticated user) — powers mobile's plan-upgrade screen.
     * Same tier names (FREE/BASIC/PREMIUM) in both contexts, different price/limit.
     */
    @GetMapping("/plans")
    @Operation(summary = "List active subscription plans for the given context (PERSONAL or ORG)")
    public ResponseEntity<List<SubscriptionPlan>> listPlans(
            @RequestParam(defaultValue = "PERSONAL") String context) {
        return ResponseEntity.ok(paymentService.getActivePlans(context.toUpperCase()));
    }

    // ─── Admin transaction queries ────────────────────────────────────────────────

    /**
     * GET /api/v1/payments/transactions
     *
     * Every transaction across all users, newest first. Powers admin-web's refunds page.
     * (myTransactions above is caller-scoped only — this is the admin equivalent.)
     */
    @GetMapping("/transactions")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "List all transactions across all users (ADMIN)")
    public ResponseEntity<List<PaymentTransaction>> allTransactions() {
        return ResponseEntity.ok(paymentService.getAllTransactions());
    }

    // ─── Refund Management (ADMIN only) ──────────────────────────────────────────

    /**
     * POST /api/v1/payments/{razorpayPaymentId}/refund
     *
     * Initiates a (partial or full) refund via Razorpay.
     * Requires ADMIN role. Publishes REFUND_INITIATED event so the seller
     * receives an email confirming the refund is in progress.
     */
    @PostMapping("/{razorpayPaymentId}/refund")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Initiate a refund for a captured payment (ADMIN)")
    public ResponseEntity<RefundResponse> initiateRefund(
            @PathVariable String razorpayPaymentId,
            @Valid @RequestBody RefundRequest req,
            @AuthenticationPrincipal Jwt jwt) {

        RefundResponse response = paymentService.initiateRefund(razorpayPaymentId, req, jwt.getSubject());
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * POST /api/v1/payments/refunds/{refundId}/reject
     *
     * Admin rejects a pending refund request with a mandatory reason.
     * Publishes REFUND_REJECTED event — notification-service emails the rejection
     * reason to the seller.
     */
    @PostMapping("/refunds/{refundId}/reject")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Reject a refund request with a reason (ADMIN)")
    public ResponseEntity<Void> rejectRefund(
            @PathVariable Long refundId,
            @Valid @RequestBody RejectRefundRequest req,
            @AuthenticationPrincipal Jwt jwt) {

        paymentService.rejectRefund(refundId, req, jwt.getSubject());
        return ResponseEntity.ok().build();
    }

    /**
     * GET /api/v1/payments/transactions/{transactionId}/refunds
     *
     * Lists all refund records for a transaction.
     */
    @GetMapping("/transactions/{transactionId}/refunds")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "List refunds for a transaction (ADMIN)")
    public ResponseEntity<List<RefundEntity>> listRefunds(@PathVariable Long transactionId) {
        return ResponseEntity.ok(paymentService.getRefundsForTransaction(transactionId));
    }
}
