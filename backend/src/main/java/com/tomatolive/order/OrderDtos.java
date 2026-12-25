package com.tomatolive.order;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class OrderDtos {
    private OrderDtos() {}

    public record OrderItemRequest(
            @NotBlank @Size(max = 160) String name,
            @Min(1) int quantity,
            @NotNull @DecimalMin("0.01") BigDecimal unitPrice
    ) {}

    public record CreateOrderRequest(
            @NotNull Long restaurantId,
            @NotEmpty @Valid List<OrderItemRequest> items,
            Double deliveryLat,
            Double deliveryLng
    ) {}

    public record UpdateOrderStatusRequest(
            @NotNull OrderStatus status,
            @Size(max = 255) String reason
    ) {}

    public record OrderItemResponse(
            Long id,
            String name,
            int quantity,
            BigDecimal unitPrice
    ) {}

    public record OrderResponse(
            Long id,
            OrderStatus status,
            BigDecimal total,
            PaymentStatus paymentStatus,
            Long customerId,
            Long restaurantId,
            String restaurantName,
            double restaurantLat,
            double restaurantLng,
            Long assignedRiderId,
            String assignedRiderName,
            double deliveryLat,
            double deliveryLng,
            Integer etaMinutes,
            Double distanceKm,
            DelayReason delayReason,
            Instant readyAt,
            Instant acceptedAt,
            Instant pickedUpAt,
            Instant deliveredAt,
            Instant createdAt,
            Instant updatedAt,
            List<OrderItemResponse> items
    ) {
        public static OrderResponse from(Order o) {
            List<OrderItemResponse> itemDtos = o.getItems().stream()
                    .map(i -> new OrderItemResponse(i.getId(), i.getItemName(), i.getQuantity(), i.getUnitPrice()))
                    .toList();
            return new OrderResponse(
                    o.getId(),
                    o.getStatus(),
                    o.getTotal(),
                    o.getPaymentStatus(),
                    o.getCustomer().getId(),
                    o.getRestaurant().getId(),
                    o.getRestaurant().getName(),
                    o.getRestaurant().getLatitude(),
                    o.getRestaurant().getLongitude(),
                    o.getAssignedRider() != null ? o.getAssignedRider().getId() : null,
                    o.getAssignedRider() != null ? o.getAssignedRider().getFullName() : null,
                    o.getDeliveryLat(),
                    o.getDeliveryLng(),
                    o.getEtaMinutes(),
                    o.getDistanceKm(),
                    o.getDelayReason(),
                    o.getReadyAt(),
                    o.getAcceptedAt(),
                    o.getPickedUpAt(),
                    o.getDeliveredAt(),
                    o.getCreatedAt(),
                    o.getUpdatedAt(),
                    itemDtos
            );
        }
    }

    public record StatusHistoryResponse(
            Long id,
            OrderStatus fromStatus,
            OrderStatus toStatus,
            Long changedByUserId,
            String changedByRole,
            String note,
            Instant createdAt
    ) {}
}
