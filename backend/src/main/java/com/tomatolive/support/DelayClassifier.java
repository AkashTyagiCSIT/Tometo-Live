package com.tomatolive.support;

import com.tomatolive.dispatch.DispatchOffer;
import com.tomatolive.location.LocationDtos;
import com.tomatolive.order.DelayReason;
import com.tomatolive.order.Order;
import com.tomatolive.order.OrderStatus;
import com.tomatolive.order.PaymentStatus;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Deterministic operational delay reason classifier derived solely from real backend facts.
 */
@Component
public class DelayClassifier {

    public DelayReason classify(Order order,
                                List<DispatchOffer> offers,
                                Optional<LocationDtos.RiderLocationState> riderLoc,
                                long onlineNearbyRiders,
                                Instant now) {
        if (order.getStatus() == OrderStatus.CANCELLED) {
            return DelayReason.CANCELLED;
        }
        if (order.getStatus() == OrderStatus.DELIVERED) {
            return DelayReason.NONE;
        }
        if (order.getStatus() == OrderStatus.PLACED && order.getPaymentStatus() != PaymentStatus.PAID) {
            return DelayReason.PAYMENT_PENDING;
        }
        if (order.getStatus() == OrderStatus.PLACED || order.getStatus() == OrderStatus.ACCEPTED) {
            long ageMins = Duration.between(order.getCreatedAt(), now).toMinutes();
            if (ageMins >= 15) {
                return DelayReason.RESTAURANT_DELAY;
            }
            return DelayReason.NONE;
        }
        if (order.getStatus() == OrderStatus.READY && order.getAssignedRider() == null) {
            long expiredCount = offers.stream().filter(o -> o.getStatus() == DispatchOffer.Status.EXPIRED).count();
            boolean hasPending = offers.stream().anyMatch(o -> o.getStatus() == DispatchOffer.Status.PENDING
                    && o.getExpiresAt().isAfter(now));
            if (expiredCount >= 2) {
                return DelayReason.OFFER_EXPIRED_CHURN;
            }
            if (onlineNearbyRiders == 0 && !hasPending) {
                return DelayReason.RIDER_UNAVAILABLE;
            }
            if (order.getReadyAt() != null && Duration.between(order.getReadyAt(), now).toMinutes() >= 5) {
                return expiredCount > 0 ? DelayReason.OFFER_EXPIRED_CHURN : DelayReason.RIDER_UNAVAILABLE;
            }
            return DelayReason.NONE;
        }
        if (order.getAssignedRider() != null && riderLoc.isPresent() && !riderLoc.get().online()) {
            return DelayReason.RIDER_OFFLINE;
        }
        if (order.getStatus() == OrderStatus.PICKED_UP && order.getPickedUpAt() != null) {
            long transitMins = Duration.between(order.getPickedUpAt(), now).toMinutes();
            if (transitMins >= 30) {
                return DelayReason.RIDER_DELAY;
            }
        }
        if (order.getStatus() == OrderStatus.READY && order.getAssignedRider() != null
                && order.getReadyAt() != null && Duration.between(order.getReadyAt(), now).toMinutes() >= 15) {
            return DelayReason.RIDER_DELAY;
        }
        return DelayReason.NONE;
    }
}
