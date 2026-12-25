package com.tomatolive.order;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.auth.SecurityUtils;
import com.tomatolive.auth.UserPrincipal;
import com.tomatolive.common.exception.ApiException;
import com.tomatolive.common.exception.ErrorCode;
import com.tomatolive.common.util.GeoMath;
import com.tomatolive.common.util.HashUtil;
import com.tomatolive.user.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

@Service
public class OrderService {

    private final OrderRepository orderRepository;
    private final OrderStatusHistoryRepository historyRepository;
    private final IdempotencyKeyRepository idempotencyKeyRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final CustomerRepository customerRepository;
    private final RestaurantRepository restaurantRepository;
    private final OrderStateMachine stateMachine;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher eventPublisher;
    private final String dispatchTopic;
    private final String statusTopic;

    public OrderService(OrderRepository orderRepository,
                        OrderStatusHistoryRepository historyRepository,
                        IdempotencyKeyRepository idempotencyKeyRepository,
                        OutboxEventRepository outboxEventRepository,
                        CustomerRepository customerRepository,
                        RestaurantRepository restaurantRepository,
                        OrderStateMachine stateMachine,
                        ObjectMapper objectMapper,
                        ApplicationEventPublisher eventPublisher,
                        @Value("${tomato.kafka.topics.dispatch}") String dispatchTopic,
                        @Value("${tomato.kafka.topics.status}") String statusTopic) {
        this.orderRepository = orderRepository;
        this.historyRepository = historyRepository;
        this.idempotencyKeyRepository = idempotencyKeyRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.customerRepository = customerRepository;
        this.restaurantRepository = restaurantRepository;
        this.stateMachine = stateMachine;
        this.objectMapper = objectMapper;
        this.eventPublisher = eventPublisher;
        this.dispatchTopic = dispatchTopic;
        this.statusTopic = statusTopic;
    }

    public record IdempotentOrderResult(int httpStatus, String rawJsonBody, boolean replayed) {}

    @Transactional
    public IdempotentOrderResult createOrder(OrderDtos.CreateOrderRequest req,
                                             String idempotencyKey,
                                             UserPrincipal principal) {
        SecurityUtils.requireRole(principal, UserRole.CUSTOMER, UserRole.ADMIN);

        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new ApiException(ErrorCode.MISSING_IDEMPOTENCY_KEY,
                    "Header 'Idempotency-Key' is required for order creation");
        }
        String cleanKey = idempotencyKey.trim();
        String requestHash = HashUtil.sha256Hex(toJson(req));

        Optional<IdempotencyKey> existing = idempotencyKeyRepository
                .findByUserIdAndIdempotencyKey(principal.userId(), cleanKey);
        if (existing.isPresent()) {
            IdempotencyKey saved = existing.get();
            if (!saved.getRequestHash().equals(requestHash)) {
                throw new ApiException(ErrorCode.IDEMPOTENCY_KEY_CONFLICT,
                        "Idempotency-Key '" + cleanKey + "' was already used with a different request payload");
            }
            return new IdempotentOrderResult(saved.getResponseStatus(), saved.getResponseBody(), true);
        }

        Customer customer = resolveCustomerForOrder(principal);
        Restaurant restaurant = restaurantRepository.findById(req.restaurantId())
                .orElseThrow(() -> new ApiException(ErrorCode.RESTAURANT_NOT_FOUND,
                        "Restaurant #" + req.restaurantId() + " not found"));

        double deliveryLat = req.deliveryLat() != null ? req.deliveryLat()
                : (customer.getLatitude() != null ? customer.getLatitude() : restaurant.getLatitude() + 0.01);
        double deliveryLng = req.deliveryLng() != null ? req.deliveryLng()
                : (customer.getLongitude() != null ? customer.getLongitude() : restaurant.getLongitude() + 0.01);
        GeoMath.validateCoordinates(deliveryLat, deliveryLng);

        Order order = new Order();
        order.setCustomer(customer);
        order.setRestaurant(restaurant);
        order.setStatus(OrderStatus.PLACED);
        order.setPaymentStatus(PaymentStatus.PENDING);
        order.setDelayReason(DelayReason.PAYMENT_PENDING);
        order.setDeliveryLat(deliveryLat);
        order.setDeliveryLng(deliveryLng);

        BigDecimal total = BigDecimal.ZERO;
        for (OrderDtos.OrderItemRequest itemReq : req.items()) {
            BigDecimal lineTotal = itemReq.unitPrice()
                    .multiply(BigDecimal.valueOf(itemReq.quantity()))
                    .setScale(2, RoundingMode.HALF_UP);
            total = total.add(lineTotal);
            order.addItem(new OrderItem(itemReq.name().trim(), itemReq.quantity(),
                    itemReq.unitPrice().setScale(2, RoundingMode.HALF_UP)));
        }
        order.setTotal(total.setScale(2, RoundingMode.HALF_UP));
        order = orderRepository.save(order);

        historyRepository.save(new OrderStatusHistory(
                order.getId(), null, OrderStatus.PLACED,
                principal.userId(), principal.role().name(), "Order placed"
        ));

        OrderDtos.OrderResponse dto = OrderDtos.OrderResponse.from(order);
        String jsonBody = toJson(dto);

        idempotencyKeyRepository.saveAndFlush(new IdempotencyKey(
                principal.userId(), cleanKey, requestHash, 201, jsonBody,
                Instant.now().plus(24, ChronoUnit.HOURS)
        ));

        enqueueStatusChangedEvent(order, null, OrderStatus.PLACED);
        return new IdempotentOrderResult(201, jsonBody, false);
    }

    @Transactional
    public OrderDtos.OrderResponse updateStatus(Long orderId,
                                                OrderDtos.UpdateOrderStatusRequest req,
                                                UserPrincipal principal) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ApiException(ErrorCode.ORDER_NOT_FOUND, "Order #" + orderId + " not found"));

        enforceStatusOwnership(order, principal);
        stateMachine.validateTransition(order, req.status(), principal.role());

        OrderStatus previous = order.getStatus();
        OrderStatus target = req.status();
        Instant now = Instant.now();

        order.setStatus(target);
        order.setUpdatedAt(now);

        switch (target) {
            case ACCEPTED -> {
                order.setAcceptedAt(now);
                order.setDelayReason(DelayReason.NONE);
            }
            case READY -> {
                order.setReadyAt(now);
                order.setDelayReason(DelayReason.NONE);
                enqueueDispatchEvent(order, 1, List.of());
            }
            case PICKED_UP -> {
                order.setPickedUpAt(now);
                order.setDelayReason(DelayReason.NONE);
            }
            case DELIVERED -> {
                order.setDeliveredAt(now);
                order.setEtaMinutes(0);
                order.setDistanceKm(0.0);
                order.setDelayReason(DelayReason.NONE);
                Long riderId = order.getAssignedRider() != null ? order.getAssignedRider().getId() : null;
                eventPublisher.publishEvent(new OrderEvents.OrderTerminalEvent(order.getId(), riderId, OrderStatus.DELIVERED));
            }
            case CANCELLED -> {
                order.setCancellationNote(req.reason());
                order.setDelayReason(DelayReason.CANCELLED);
                if (order.getPaymentStatus() == PaymentStatus.PAID) {
                    order.setPaymentStatus(PaymentStatus.REFUND_PENDING);
                }
                Long riderId = order.getAssignedRider() != null ? order.getAssignedRider().getId() : null;
                eventPublisher.publishEvent(new OrderEvents.OrderTerminalEvent(order.getId(), riderId, OrderStatus.CANCELLED));
            }
            default -> {}
        }

        orderRepository.save(order);
        historyRepository.save(new OrderStatusHistory(
                order.getId(), previous, target,
                principal.userId(), principal.role().name(),
                req.reason() != null ? req.reason() : ("Status changed to " + target)
        ));

        enqueueStatusChangedEvent(order, previous, target);
        Order detailed = orderRepository.findDetailedById(order.getId()).orElse(order);
        return OrderDtos.OrderResponse.from(detailed);
    }

    @Transactional(readOnly = true)
    public OrderDtos.OrderResponse getOrder(Long orderId, UserPrincipal principal) {
        Order order = orderRepository.findDetailedById(orderId)
                .orElseThrow(() -> new ApiException(ErrorCode.ORDER_NOT_FOUND, "Order #" + orderId + " not found"));
        enforceReadOwnership(order, principal);
        return OrderDtos.OrderResponse.from(order);
    }

    @Transactional(readOnly = true)
    public List<OrderDtos.OrderResponse> listMyOrders(UserPrincipal principal) {
        List<Order> orders = switch (principal.role()) {
            case CUSTOMER -> orderRepository.findByCustomerIdDetailed(principal.actorId());
            case RESTAURANT -> orderRepository.findByRestaurantIdDetailed(principal.actorId());
            case RIDER -> orderRepository.findActiveByRiderId(principal.actorId());
            case ADMIN -> orderRepository.findTopRecentDetailed();
        };
        return orders.stream().map(OrderDtos.OrderResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public List<OrderDtos.StatusHistoryResponse> getHistory(Long orderId, UserPrincipal principal) {
        Order order = orderRepository.findDetailedById(orderId)
                .orElseThrow(() -> new ApiException(ErrorCode.ORDER_NOT_FOUND, "Order #" + orderId + " not found"));
        enforceReadOwnership(order, principal);
        return historyRepository.findByOrderIdOrderByCreatedAtAsc(orderId).stream()
                .map(h -> new OrderDtos.StatusHistoryResponse(
                        h.getId(), h.getFromStatus(), h.getToStatus(),
                        h.getChangedByUserId(), h.getChangedByRole(), h.getNote(), h.getCreatedAt()))
                .toList();
    }

    public void enforceReadOwnership(Order order, UserPrincipal p) {
        if (SecurityUtils.isAdmin(p)) return;
        boolean allowed = switch (p.role()) {
            case CUSTOMER -> p.actorId() != null && p.actorId().equals(order.getCustomer().getId());
            case RESTAURANT -> p.actorId() != null && p.actorId().equals(order.getRestaurant().getId());
            case RIDER -> p.actorId() != null && order.getAssignedRider() != null
                    && p.actorId().equals(order.getAssignedRider().getId());
            case ADMIN -> true;
        };
        if (!allowed) {
            throw new ApiException(ErrorCode.FORBIDDEN, "Not authorized to access order #" + order.getId());
        }
    }

    private void enforceStatusOwnership(Order order, UserPrincipal p) {
        if (SecurityUtils.isAdmin(p)) return;
        boolean allowed = switch (p.role()) {
            case RESTAURANT -> p.actorId() != null && p.actorId().equals(order.getRestaurant().getId());
            case CUSTOMER -> p.actorId() != null && p.actorId().equals(order.getCustomer().getId());
            case RIDER -> p.actorId() != null && order.getAssignedRider() != null
                    && p.actorId().equals(order.getAssignedRider().getId());
            case ADMIN -> true;
        };
        if (!allowed) {
            throw new ApiException(ErrorCode.FORBIDDEN, "Not authorized to update order #" + order.getId());
        }
    }

    private Customer resolveCustomerForOrder(UserPrincipal principal) {
        if (principal.role() == UserRole.CUSTOMER && principal.actorId() != null) {
            return customerRepository.findById(principal.actorId())
                    .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Customer profile not found"));
        }
        return customerRepository.findAll().stream().findFirst()
                .orElseThrow(() -> new ApiException(ErrorCode.BAD_REQUEST, "No customer exists in the system"));
    }

    private void enqueueDispatchEvent(Order order, int attempt, List<Long> excludedRiders) {
        OrderEvents.DispatchRequestPayload payload = new OrderEvents.DispatchRequestPayload(
                order.getId(),
                order.getRestaurant().getId(),
                order.getRestaurant().getLatitude(),
                order.getRestaurant().getLongitude(),
                order.getDeliveryLat(),
                order.getDeliveryLng(),
                attempt,
                excludedRiders,
                Instant.now()
        );
        outboxEventRepository.save(new OutboxEvent(
                "ORDER",
                String.valueOf(order.getId()),
                dispatchTopic,
                "ORDER_READY_FOR_DISPATCH",
                toJson(payload)
        ));
    }

    public void enqueueStatusChangedEvent(Order order, OrderStatus from, OrderStatus to) {
        OrderEvents.OrderStatusChangedPayload payload = new OrderEvents.OrderStatusChangedPayload(
                order.getId(),
                from,
                to,
                order.getPaymentStatus(),
                order.getAssignedRider() != null ? order.getAssignedRider().getId() : null,
                order.getEtaMinutes(),
                Instant.now()
        );
        outboxEventRepository.save(new OutboxEvent(
                "ORDER",
                String.valueOf(order.getId()),
                statusTopic,
                "ORDER_STATUS_CHANGED",
                toJson(payload)
        ));
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            throw new IllegalStateException("JSON serialization failed", e);
        }
    }
}
