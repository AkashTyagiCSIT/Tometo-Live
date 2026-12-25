package com.tomatolive.support;

import com.tomatolive.dispatch.DispatchOffer;
import com.tomatolive.dispatch.DispatchOfferRepository;
import com.tomatolive.location.LocationDtos;
import com.tomatolive.location.RiderGeoRepository;
import com.tomatolive.order.Order;
import com.tomatolive.order.OrderStatusHistory;
import com.tomatolive.order.OrderStatusHistoryRepository;
import com.tomatolive.payment.PaymentEvent;
import com.tomatolive.payment.PaymentEventRepository;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.*;

/**
 * Read-only backend tools invoked by SupportAiService so every answer is grounded
 * in live PostgreSQL + Redis state (never fabricated).
 */
@Component
public class SupportTools {

    private final OrderStatusHistoryRepository historyRepository;
    private final DispatchOfferRepository offerRepository;
    private final PaymentEventRepository paymentEventRepository;
    private final RiderGeoRepository geoRepository;

    public SupportTools(OrderStatusHistoryRepository historyRepository,
                        DispatchOfferRepository offerRepository,
                        PaymentEventRepository paymentEventRepository,
                        RiderGeoRepository geoRepository) {
        this.historyRepository = historyRepository;
        this.offerRepository = offerRepository;
        this.paymentEventRepository = paymentEventRepository;
        this.geoRepository = geoRepository;
    }

    public Map<String, Object> getOrderDetails(Order order) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("orderId", order.getId());
        m.put("status", order.getStatus().name());
        m.put("paymentStatus", order.getPaymentStatus().name());
        m.put("total", order.getTotal());
        m.put("restaurantName", order.getRestaurant().getName());
        m.put("assignedRiderId", order.getAssignedRider() != null ? order.getAssignedRider().getId() : null);
        m.put("etaMinutes", order.getEtaMinutes());
        m.put("distanceKm", order.getDistanceKm());
        m.put("createdAt", order.getCreatedAt().toString());
        m.put("readyAt", order.getReadyAt() != null ? order.getReadyAt().toString() : null);
        m.put("pickedUpAt", order.getPickedUpAt() != null ? order.getPickedUpAt().toString() : null);
        m.put("deliveredAt", order.getDeliveredAt() != null ? order.getDeliveredAt().toString() : null);
        return m;
    }

    public List<Map<String, Object>> getOrderTimeline(Long orderId) {
        List<OrderStatusHistory> events = historyRepository.findByOrderIdOrderByCreatedAtAsc(orderId);
        return events.stream().map(e -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("from", e.getFromStatus() != null ? e.getFromStatus().name() : null);
            row.put("to", e.getToStatus().name());
            row.put("role", e.getChangedByRole());
            row.put("note", e.getNote());
            row.put("at", e.getCreatedAt().toString());
            return row;
        }).toList();
    }

    public Map<String, Object> getActiveDispatchInfo(Order order, Instant now) {
        List<DispatchOffer> offers = offerRepository.findByOrderIdOrderByAttemptNumberAscOfferedAtAsc(order.getId());
        long expired = offers.stream().filter(o -> o.getStatus() == DispatchOffer.Status.EXPIRED).count();
        long pending = offers.stream().filter(o -> o.getStatus() == DispatchOffer.Status.PENDING
                && o.getExpiresAt().isAfter(now)).count();
        long nearbyOnline = geoRepository.findOnlineNearby(
                order.getRestaurant().getLatitude(), order.getRestaurant().getLongitude(), 8.0, 25).size();

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("totalOffersSent", offers.size());
        m.put("activePendingOffers", pending);
        m.put("expiredOffers", expired);
        m.put("nearbyOnlineRidersWithin8km", nearbyOnline);
        return m;
    }

    public Map<String, Object> getLiveTrackingInfo(Order order) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (order.getAssignedRider() == null) {
            m.put("riderAssigned", false);
            return m;
        }
        Optional<LocationDtos.RiderLocationState> state = geoRepository.getState(order.getAssignedRider().getId());
        m.put("riderAssigned", true);
        m.put("riderId", order.getAssignedRider().getId());
        m.put("riderOnline", state.map(LocationDtos.RiderLocationState::online).orElse(false));
        m.put("etaMinutes", order.getEtaMinutes());
        m.put("distanceRemainingKm", order.getDistanceKm());
        state.ifPresent(s -> {
            m.put("latitude", s.latitude());
            m.put("longitude", s.longitude());
            m.put("lastPingSecondsAgo", Math.max(0, (Instant.now().toEpochMilli() - s.lastPingEpochMs()) / 1000));
        });
        return m;
    }

    public Map<String, Object> getPaymentStatus(Order order) {
        List<PaymentEvent> events = paymentEventRepository.findByOrderIdOrderByProcessedAtDesc(order.getId());
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("paymentStatus", order.getPaymentStatus().name());
        m.put("recordedEvents", events.size());
        if (!events.isEmpty()) {
            m.put("latestEventType", events.get(0).getEventType());
            m.put("latestProcessedAt", events.get(0).getProcessedAt().toString());
        }
        return m;
    }
}
