package com.tomatolive.order;

import java.time.Instant;
import java.util.List;

/**
 * Internal Spring application events & Kafka JSON payloads decoupled from the dispatch module.
 */
public final class OrderEvents {
    private OrderEvents() {}

    public record OrderTerminalEvent(Long orderId, Long riderId, OrderStatus newStatus) {}

    public record DispatchRequestPayload(
            Long orderId,
            Long restaurantId,
            double restaurantLat,
            double restaurantLng,
            double deliveryLat,
            double deliveryLng,
            int attemptNumber,
            List<Long> excludedRiderIds,
            Instant requestedAt
    ) {}

    public record OrderStatusChangedPayload(
            Long orderId,
            OrderStatus fromStatus,
            OrderStatus toStatus,
            PaymentStatus paymentStatus,
            Long assignedRiderId,
            Integer etaMinutes,
            Instant occurredAt
    ) {}
}
