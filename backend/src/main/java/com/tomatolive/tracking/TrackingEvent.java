package com.tomatolive.tracking;

import com.tomatolive.order.OrderStatus;
import java.time.Instant;

public record TrackingEvent(
        Long orderId,
        OrderStatus status,
        Long riderId,
        Double latitude,
        Double longitude,
        Double distanceRemainingKm,
        Integer etaMinutes,
        boolean riderOnline,
        Instant updatedAt
) {}
