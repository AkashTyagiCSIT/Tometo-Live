package com.tomatolive.order;

import com.tomatolive.auth.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/orders")
@Tag(name = "Orders", description = "Idempotent order creation, state machine lifecycle, and history")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Place a new order (requires Idempotency-Key header)")
    public ResponseEntity<String> createOrder(
            @Parameter(description = "Unique client key preventing duplicate order creation", required = true)
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody OrderDtos.CreateOrderRequest request) {
        OrderService.IdempotentOrderResult result =
                orderService.createOrder(request, idempotencyKey, SecurityUtils.requirePrincipal());
        return ResponseEntity.status(result.httpStatus())
                .header("X-Idempotent-Replay", String.valueOf(result.replayed()))
                .contentType(MediaType.APPLICATION_JSON)
                .body(result.rawJsonBody());
    }

    @GetMapping
    @Operation(summary = "List orders visible to the authenticated actor")
    public ResponseEntity<List<OrderDtos.OrderResponse>> listOrders() {
        return ResponseEntity.ok(orderService.listMyOrders(SecurityUtils.requirePrincipal()));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get order details (includes id, status, total)")
    public ResponseEntity<OrderDtos.OrderResponse> getOrder(@PathVariable Long id) {
        return ResponseEntity.ok(orderService.getOrder(id, SecurityUtils.requirePrincipal()));
    }

    @PostMapping("/{id}/status")
    @Operation(summary = "Transition order status through the enforced state machine")
    public ResponseEntity<OrderDtos.OrderResponse> updateStatus(
            @PathVariable Long id,
            @Valid @RequestBody OrderDtos.UpdateOrderStatusRequest request) {
        return ResponseEntity.ok(orderService.updateStatus(id, request, SecurityUtils.requirePrincipal()));
    }

    @GetMapping("/{id}/history")
    @Operation(summary = "Get audit timeline of status transitions for an order")
    public ResponseEntity<List<OrderDtos.StatusHistoryResponse>> getHistory(@PathVariable Long id) {
        return ResponseEntity.ok(orderService.getHistory(id, SecurityUtils.requirePrincipal()));
    }
}
