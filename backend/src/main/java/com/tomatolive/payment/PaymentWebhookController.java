package com.tomatolive.payment;

import com.tomatolive.auth.SecurityUtils;
import com.tomatolive.auth.UserPrincipal;
import com.tomatolive.order.Order;
import com.tomatolive.order.OrderRepository;
import com.tomatolive.order.OrderService;
import com.tomatolive.common.exception.ApiException;
import com.tomatolive.common.exception.ErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payments")
@Tag(name = "Payments", description = "HMAC-signed payment webhook ingestion and replay protection")
public class PaymentWebhookController {

    private final PaymentWebhookService webhookService;
    private final OrderRepository orderRepository;
    private final OrderService orderService;

    public PaymentWebhookController(PaymentWebhookService webhookService,
                                    OrderRepository orderRepository,
                                    OrderService orderService) {
        this.webhookService = webhookService;
        this.orderRepository = orderRepository;
        this.orderService = orderService;
    }

    @PostMapping(value = "/webhook", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Receive signed payment webhook (X-Signature: t=<unix>,v1=<hex HMAC-SHA256>)")
    public ResponseEntity<PaymentDtos.WebhookAckResponse> handleWebhook(
            @RequestHeader(value = "X-Signature", required = false) String signatureHeader,
            @RequestBody byte[] rawBody) {
        return ResponseEntity.ok(webhookService.processWebhook(signatureHeader, rawBody));
    }

    @PostMapping("/mock/{orderId}/pay")
    @Operation(summary = "Mock provider helper for UI/demo: emits a validly signed payment.succeeded webhook")
    public ResponseEntity<PaymentDtos.WebhookAckResponse> mockPay(@PathVariable Long orderId) {
        UserPrincipal p = SecurityUtils.requirePrincipal();
        Order order = orderRepository.findDetailedById(orderId)
                .orElseThrow(() -> new ApiException(ErrorCode.ORDER_NOT_FOUND, "Order #" + orderId + " not found"));
        orderService.enforceReadOwnership(order, p);
        return ResponseEntity.ok(webhookService.simulateSignedPayment(orderId));
    }
}
