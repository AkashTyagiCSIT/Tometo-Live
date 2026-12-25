package com.tomatolive.tracking;

import com.tomatolive.auth.SecurityUtils;
import com.tomatolive.common.exception.ApiException;
import com.tomatolive.common.exception.ErrorCode;
import com.tomatolive.location.LocationDtos;
import com.tomatolive.location.RiderGeoRepository;
import com.tomatolive.order.Order;
import com.tomatolive.order.OrderRepository;
import com.tomatolive.order.OrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Instant;
import java.util.Optional;

@RestController
@RequestMapping("/api/orders")
@Tag(name = "Live Tracking", description = "SSE stream (GET /api/orders/{id}/track) and STOMP WebSocket (/ws -> /topic/orders/{id})")
public class TrackingController {

    private final OrderRepository orderRepository;
    private final OrderService orderService;
    private final RiderGeoRepository geoRepository;
    private final EtaCalculator etaCalculator;
    private final TrackingGateway trackingGateway;

    public TrackingController(OrderRepository orderRepository,
                              OrderService orderService,
                              RiderGeoRepository geoRepository,
                              EtaCalculator etaCalculator,
                              TrackingGateway trackingGateway) {
        this.orderRepository = orderRepository;
        this.orderService = orderService;
        this.geoRepository = geoRepository;
        this.etaCalculator = etaCalculator;
        this.trackingGateway = trackingGateway;
    }

    @GetMapping(value = "/{id}/track", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Transactional(readOnly = true)
    @Operation(summary = "Subscribe to real-time rider location, status, and updating ETA via SSE")
    public SseEmitter trackOrder(@PathVariable Long id) {
        Order order = orderRepository.findDetailedById(id)
                .orElseThrow(() -> new ApiException(ErrorCode.ORDER_NOT_FOUND, "Order #" + id + " not found"));
        orderService.enforceReadOwnership(order, SecurityUtils.requirePrincipal());

        Long riderId = order.getAssignedRider() != null ? order.getAssignedRider().getId() : null;
        Optional<LocationDtos.RiderLocationState> state =
                riderId != null ? geoRepository.getState(riderId) : Optional.empty();

        Double lat = state.map(LocationDtos.RiderLocationState::latitude).orElse(null);
        Double lng = state.map(LocationDtos.RiderLocationState::longitude).orElse(null);
        Double speed = state.map(LocationDtos.RiderLocationState::speedKmh).orElse(null);
        boolean online = state.map(LocationDtos.RiderLocationState::online).orElse(false);
        EtaCalculator.EtaResult eta = etaCalculator.calculate(order, lat, lng, speed);

        TrackingEvent snapshot = new TrackingEvent(
                order.getId(), order.getStatus(), riderId, lat, lng,
                eta.distanceRemainingKm(), eta.etaMinutes(), online, Instant.now());

        return trackingGateway.register(id, snapshot);
    }
}
