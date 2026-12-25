package com.tomatolive.admin;

import com.tomatolive.dispatch.DispatchDtos;
import com.tomatolive.dispatch.DispatchPolicies;
import com.tomatolive.location.RiderGeoRepository;
import com.tomatolive.order.Order;
import com.tomatolive.order.OrderDtos;
import com.tomatolive.order.OrderRepository;
import com.tomatolive.order.OrderStatus;
import com.tomatolive.user.Rider;
import com.tomatolive.user.RiderRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/admin")
@Tag(name = "Admin Operations", description = "Live fleet metrics, surge indicators, and order ops monitoring")
public class AdminOpsController {

    private final OrderRepository orderRepository;
    private final RiderRepository riderRepository;
    private final RiderGeoRepository geoRepository;
    private final DispatchPolicies dispatchPolicies;

    public AdminOpsController(OrderRepository orderRepository,
                              RiderRepository riderRepository,
                              RiderGeoRepository geoRepository,
                              DispatchPolicies dispatchPolicies) {
        this.orderRepository = orderRepository;
        this.riderRepository = riderRepository;
        this.geoRepository = geoRepository;
        this.dispatchPolicies = dispatchPolicies;
    }

    public record RiderSummary(Long id, String name, boolean online, int activeOrdersCount,
                               int maxCapacity, Double lastLatitude, Double lastLongitude,
                               Instant lastLocationAt) {}

    public record OpsDashboard(
            Map<String, Long> ordersByStatus,
            Map<String, Long> delayBreakdown,
            long onlineRidersRedis,
            long onlineRidersDb,
            long totalRiders,
            DispatchDtos.SurgeSnapshot surge,
            List<OrderDtos.OrderResponse> recentOrders,
            List<RiderSummary> riders
    ) {}

    @GetMapping("/overview")
    @Operation(summary = "Return platform ops overview including surge state, fleet load, and delay reasons")
    public OpsDashboard overview() {
        List<Order> allOrders = orderRepository.findTopRecentDetailed();
        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (OrderStatus s : OrderStatus.values()) {
            byStatus.put(s.name(), orderRepository.countByStatus(s));
        }

        Map<String, Long> delayCounts = allOrders.stream()
                .collect(Collectors.groupingBy(o -> o.getDelayReason().name(), Collectors.counting()));

        List<Rider> riders = riderRepository.findAll();
        long freeRiders = riders.stream().filter(r -> r.isOnline() && r.hasSpareCapacity()).count();
        long onlineDb = riders.stream().filter(Rider::isOnline).count();
        long onlineRedis = 0L;
        try {
            onlineRedis = geoRepository.countOnline(Instant.now().toEpochMilli());
        } catch (Exception ignored) {}

        List<RiderSummary> riderDtos = riders.stream()
                .limit(120)
                .map(r -> new RiderSummary(r.getId(), r.getFullName(), r.isOnline(),
                        r.getActiveOrdersCount(), r.getMaxCapacity(),
                        r.getLastLatitude(), r.getLastLongitude(), r.getLastLocationAt()))
                .toList();

        List<OrderDtos.OrderResponse> recentDtos = allOrders.stream()
                .limit(60)
                .map(OrderDtos.OrderResponse::from)
                .toList();

        return new OpsDashboard(
                byStatus,
                delayCounts,
                onlineRedis,
                onlineDb,
                riders.size(),
                dispatchPolicies.computeSurge(Math.max(freeRiders, onlineRedis)),
                recentDtos,
                riderDtos
        );
    }
}
