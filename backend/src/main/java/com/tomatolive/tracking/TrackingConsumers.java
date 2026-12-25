package com.tomatolive.tracking;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.location.LocationDtos;
import com.tomatolive.location.RiderGeoRepository;
import com.tomatolive.order.Order;
import com.tomatolive.order.OrderEvents;
import com.tomatolive.order.OrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Component
public class TrackingConsumers {

    private static final Logger log = LoggerFactory.getLogger(TrackingConsumers.class);

    private final OrderRepository orderRepository;
    private final RiderGeoRepository geoRepository;
    private final EtaCalculator etaCalculator;
    private final TrackingGateway trackingGateway;
    private final ObjectMapper objectMapper;

    public TrackingConsumers(OrderRepository orderRepository,
                             RiderGeoRepository geoRepository,
                             EtaCalculator etaCalculator,
                             TrackingGateway trackingGateway,
                             ObjectMapper objectMapper) {
        this.orderRepository = orderRepository;
        this.geoRepository = geoRepository;
        this.etaCalculator = etaCalculator;
        this.trackingGateway = trackingGateway;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(topics = "${tomato.kafka.topics.location}", groupId = "tomato-tracking-location")
    @Transactional
    public void onRiderLocation(String rawJson) {
        try {
            LocationDtos.RiderLocationKafkaEvent evt =
                    objectMapper.readValue(rawJson, LocationDtos.RiderLocationKafkaEvent.class);

            List<Order> activeOrders = orderRepository.findActiveByRiderId(evt.riderId());
            for (Order order : activeOrders) {
                EtaCalculator.EtaResult eta = etaCalculator.calculate(
                        order, evt.latitude(), evt.longitude(), evt.speedKmh());
                order.setEtaMinutes(eta.etaMinutes());
                order.setDistanceKm(eta.distanceRemainingKm());
                orderRepository.save(order);

                trackingGateway.publish(new TrackingEvent(
                        order.getId(),
                        order.getStatus(),
                        evt.riderId(),
                        evt.latitude(),
                        evt.longitude(),
                        eta.distanceRemainingKm(),
                        eta.etaMinutes(),
                        true,
                        evt.recordedAt()
                ));
            }
        } catch (Exception ex) {
            log.warn("Tracking consumer failed on location event: {}", ex.getMessage());
        }
    }

    @KafkaListener(topics = "${tomato.kafka.topics.status}", groupId = "tomato-tracking-status")
    @Transactional(readOnly = true)
    public void onOrderStatusChanged(String rawJson) {
        try {
            OrderEvents.OrderStatusChangedPayload evt =
                    objectMapper.readValue(rawJson, OrderEvents.OrderStatusChangedPayload.class);
            Optional<Order> opt = orderRepository.findDetailedById(evt.orderId());
            if (opt.isEmpty()) return;

            Order order = opt.get();
            Long riderId = order.getAssignedRider() != null ? order.getAssignedRider().getId() : null;
            Optional<LocationDtos.RiderLocationState> locState =
                    riderId != null ? geoRepository.getState(riderId) : Optional.empty();

            Double lat = locState.map(LocationDtos.RiderLocationState::latitude).orElse(null);
            Double lng = locState.map(LocationDtos.RiderLocationState::longitude).orElse(null);
            Double speed = locState.map(LocationDtos.RiderLocationState::speedKmh).orElse(null);
            boolean online = locState.map(LocationDtos.RiderLocationState::online).orElse(false);

            EtaCalculator.EtaResult eta = etaCalculator.calculate(order, lat, lng, speed);
            trackingGateway.publish(new TrackingEvent(
                    order.getId(),
                    order.getStatus(),
                    riderId,
                    lat,
                    lng,
                    eta.distanceRemainingKm(),
                    eta.etaMinutes(),
                    online,
                    Instant.now()
            ));
        } catch (Exception ex) {
            log.warn("Tracking consumer failed on status event: {}", ex.getMessage());
        }
    }
}
