package com.tomatolive.dispatch;

import com.tomatolive.common.util.GeoMath;
import com.tomatolive.order.Order;
import com.tomatolive.order.OrderRepository;
import com.tomatolive.order.OrderStatus;
import com.tomatolive.user.Rider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Bonus B1 & B2:
 *  - Route Batching: allows a rider carrying 1 active order to receive a 2nd nearby order
 *    when both pickup restaurants and drop-offs are closely clustered.
 *  - Surge-Aware Assignment: widens dispatch search radius and computes surge multiplier
 *    based on ready-unassigned demand vs. available online riders.
 */
@Component
public class DispatchPolicies {

    private final OrderRepository orderRepository;
    private final boolean batchingEnabled;
    private final double batchRestaurantKm;
    private final double batchDropoffKm;
    private final boolean surgeEnabled;
    private final double baseRadiusKm;
    private final double maxRadiusKm;

    public DispatchPolicies(OrderRepository orderRepository,
                            @Value("${tomato.dispatch.batching-enabled:true}") boolean batchingEnabled,
                            @Value("${tomato.dispatch.batch-restaurant-km:1.0}") double batchRestaurantKm,
                            @Value("${tomato.dispatch.batch-dropoff-km:1.5}") double batchDropoffKm,
                            @Value("${tomato.dispatch.surge-enabled:true}") boolean surgeEnabled,
                            @Value("${tomato.dispatch.search-radius-km:5.0}") double baseRadiusKm,
                            @Value("${tomato.dispatch.max-radius-km:12.0}") double maxRadiusKm) {
        this.orderRepository = orderRepository;
        this.batchingEnabled = batchingEnabled;
        this.batchRestaurantKm = batchRestaurantKm;
        this.batchDropoffKm = batchDropoffKm;
        this.surgeEnabled = surgeEnabled;
        this.baseRadiusKm = baseRadiusKm;
        this.maxRadiusKm = maxRadiusKm;
    }

    public boolean canBatchWithActiveOrder(Order candidateOrder, Rider rider) {
        if (!batchingEnabled || rider.getActiveOrdersCount() == 0 || !rider.hasSpareCapacity()) {
            return false;
        }
        List<Order> active = orderRepository.findActiveByRiderId(rider.getId());
        for (Order existing : active) {
            double restDist = GeoMath.haversineKm(
                    existing.getRestaurant().getLatitude(), existing.getRestaurant().getLongitude(),
                    candidateOrder.getRestaurant().getLatitude(), candidateOrder.getRestaurant().getLongitude());
            double dropDist = GeoMath.haversineKm(
                    existing.getDeliveryLat(), existing.getDeliveryLng(),
                    candidateOrder.getDeliveryLat(), candidateOrder.getDeliveryLng());
            if (restDist <= batchRestaurantKm && dropDist <= batchDropoffKm) {
                return true;
            }
        }
        return false;
    }

    public double effectiveSearchRadiusKm(int attemptNumber, long pendingReady, long freeRiders) {
        double radius = baseRadiusKm + Math.max(0, attemptNumber - 1) * 2.0;
        if (surgeEnabled && pendingReady > Math.max(1, freeRiders)) {
            radius += 2.0;
        }
        return Math.min(radius, maxRadiusKm);
    }

    public DispatchDtos.SurgeSnapshot computeSurge(long onlineFreeRiders) {
        long pendingReady = orderRepository.countByStatusAndAssignedRiderIsNull(OrderStatus.READY);
        double ratio = pendingReady / (double) Math.max(1, onlineFreeRiders);
        double multiplier = 1.0;
        String level = "NORMAL";
        if (ratio >= 2.5) {
            multiplier = 1.8;
            level = "CRITICAL";
        } else if (ratio >= 1.5) {
            multiplier = 1.4;
            level = "HIGH";
        } else if (ratio >= 0.8) {
            multiplier = 1.2;
            level = "ELEVATED";
        }
        double radius = effectiveSearchRadiusKm(1, pendingReady, onlineFreeRiders);
        return new DispatchDtos.SurgeSnapshot(pendingReady, onlineFreeRiders, multiplier, radius, level);
    }
}
