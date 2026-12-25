package com.tomatolive.dispatch;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.List;

public final class DispatchDtos {
    private DispatchDtos() {}

    /**
     * Exact automated test hook schema:
     *   {"offers": [{"offer_id": 501, "order_id": 101}]}
     */
    public record RiderOfferItem(
            @JsonProperty("offer_id") Long offerId,
            @JsonProperty("order_id") Long orderId
    ) {}

    public record RiderOffersResponse(List<RiderOfferItem> offers) {}

    public record DetailedRiderOfferItem(
            @JsonProperty("offer_id") Long offerId,
            @JsonProperty("order_id") Long orderId,
            Long riderId,
            int attemptNumber,
            double distanceKm,
            boolean isBatched,
            String status,
            Instant offeredAt,
            Instant expiresAt,
            String restaurantName,
            double restaurantLat,
            double restaurantLng,
            double deliveryLat,
            double deliveryLng
    ) {}

    public record AcceptOfferResponse(
            Long offerId,
            Long orderId,
            Long riderId,
            String status,
            int activeOrdersCount,
            int maxCapacity,
            boolean isBatched
    ) {}

    public record SurgeSnapshot(
            long pendingReadyOrders,
            long onlineFreeRiders,
            double surgeMultiplier,
            double recommendedRadiusKm,
            String level
    ) {}
}
