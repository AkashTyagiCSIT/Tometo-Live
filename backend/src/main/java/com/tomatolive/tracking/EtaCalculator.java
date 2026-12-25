package com.tomatolive.tracking;

import com.tomatolive.common.util.GeoMath;
import com.tomatolive.order.Order;
import com.tomatolive.order.OrderStatus;
import org.springframework.stereotype.Component;

/**
 * Phase-aware ETA Estimator:
 *  - Pre-pickup (READY): road(rider -> restaurant) + 2m pickup dwell + road(restaurant -> customer)
 *  - Post-pickup (PICKED_UP): road(rider -> customer)
 *  - Pre-ready (PLACED / ACCEPTED): prep estimate (12m / 8m) + road(restaurant -> customer)
 *  - Uses Haversine * 1.30 urban road detour factor and EMA-smoothed rider speed (clamped 10–45 km/h).
 */
@Component
public class EtaCalculator {

    private static final double DEFAULT_SPEED_KMH = 22.0;
    private static final double PICKUP_DWELL_MINUTES = 2.0;

    public record EtaResult(double distanceRemainingKm, int etaMinutes) {}

    public EtaResult calculate(Order order, Double riderLat, Double riderLng, Double speedKmh) {
        if (order.getStatus() == OrderStatus.DELIVERED || order.getStatus() == OrderStatus.CANCELLED) {
            return new EtaResult(0.0, 0);
        }

        double speed = (speedKmh != null && speedKmh >= 10.0 && speedKmh <= 45.0)
                ? speedKmh : DEFAULT_SPEED_KMH;

        double restLat = order.getRestaurant().getLatitude();
        double restLng = order.getRestaurant().getLongitude();
        double custLat = order.getDeliveryLat();
        double custLng = order.getDeliveryLng();

        double restToCustKm = GeoMath.roadDistanceKm(restLat, restLng, custLat, custLng);

        if (order.getStatus() == OrderStatus.PICKED_UP && riderLat != null && riderLng != null) {
            double remaining = GeoMath.roadDistanceKm(riderLat, riderLng, custLat, custLng);
            int mins = Math.max(1, (int) Math.ceil((remaining / speed) * 60.0));
            return new EtaResult(round2(remaining), mins);
        }

        if (order.getStatus() == OrderStatus.READY && riderLat != null && riderLng != null) {
            double riderToRest = GeoMath.roadDistanceKm(riderLat, riderLng, restLat, restLng);
            double totalDist = riderToRest + restToCustKm;
            double travelMins = (totalDist / speed) * 60.0 + PICKUP_DWELL_MINUTES;
            return new EtaResult(round2(totalDist), Math.max(2, (int) Math.ceil(travelMins)));
        }

        double prepBuffer = switch (order.getStatus()) {
            case PLACED -> 12.0;
            case ACCEPTED -> 8.0;
            case READY -> 4.0;
            default -> 0.0;
        };
        double estMins = prepBuffer + (restToCustKm / speed) * 60.0;
        return new EtaResult(round2(restToCustKm), Math.max(1, (int) Math.ceil(estMins)));
    }

    private double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
