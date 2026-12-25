package com.tomatolive.dispatch;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.common.exception.ApiException;
import com.tomatolive.common.exception.ErrorCode;
import com.tomatolive.location.LocationDtos;
import com.tomatolive.location.RiderGeoRepository;
import com.tomatolive.order.*;
import com.tomatolive.user.Rider;
import com.tomatolive.user.RiderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.*;

/**
 * Core M4 Dispatch Engine:
 *  - Asynchronous Kafka-driven nearest-rider matching (never blocks Order HTTP API)
 *  - Redis ZSET 30-second offer deadline scheduling + DB fallback sweep
 *  - 4-layer double-assignment prevention:
 *      1) Kafka partitioning by orderId
 *      2) Deterministic pessimistic lock order: Order -> Rider -> Offer
 *      3) Atomic conditional UPDATEs checking assigned_rider_id IS NULL & active_orders_count < max_capacity
 *      4) PostgreSQL UNIQUE(order_id) & CHECK(active_orders_count <= max_capacity) constraints
 */
@Service
public class DispatchService {

    private static final Logger log = LoggerFactory.getLogger(DispatchService.class);
    public static final String OFFER_DEADLINES_ZSET = "dispatch:offer_deadlines";

    private final OrderRepository orderRepository;
    private final RiderRepository riderRepository;
    private final DispatchOfferRepository offerRepository;
    private final OrderAssignmentRepository assignmentRepository;
    private final OrderStatusHistoryRepository historyRepository;
    private final RiderGeoRepository geoRepository;
    private final DispatchPolicies policies;
    private final StringRedisTemplate redisTemplate;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final SimpMessagingTemplate wsTemplate;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate requiresNewTx;

    private final long offerTimeoutSeconds;
    private final int maxAttempts;
    private final String dispatchTopic;
    private final String dispatchDlqTopic;

    public DispatchService(OrderRepository orderRepository,
                           RiderRepository riderRepository,
                           DispatchOfferRepository offerRepository,
                           OrderAssignmentRepository assignmentRepository,
                           OrderStatusHistoryRepository historyRepository,
                           RiderGeoRepository geoRepository,
                           DispatchPolicies policies,
                           StringRedisTemplate redisTemplate,
                           KafkaTemplate<String, String> kafkaTemplate,
                           SimpMessagingTemplate wsTemplate,
                           ObjectMapper objectMapper,
                           PlatformTransactionManager txManager,
                           @Value("${tomato.dispatch.offer-timeout-seconds:30}") long offerTimeoutSeconds,
                           @Value("${tomato.dispatch.max-attempts:8}") int maxAttempts,
                           @Value("${tomato.kafka.topics.dispatch}") String dispatchTopic,
                           @Value("${tomato.kafka.topics.dispatch-dlq}") String dispatchDlqTopic) {
        this.orderRepository = orderRepository;
        this.riderRepository = riderRepository;
        this.offerRepository = offerRepository;
        this.assignmentRepository = assignmentRepository;
        this.historyRepository = historyRepository;
        this.geoRepository = geoRepository;
        this.policies = policies;
        this.redisTemplate = redisTemplate;
        this.kafkaTemplate = kafkaTemplate;
        this.wsTemplate = wsTemplate;
        this.objectMapper = objectMapper;
        this.requiresNewTx = new TransactionTemplate(txManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.offerTimeoutSeconds = offerTimeoutSeconds;
        this.maxAttempts = maxAttempts;
        this.dispatchTopic = dispatchTopic;
        this.dispatchDlqTopic = dispatchDlqTopic;
    }

    @Transactional
    public void processDispatchRequest(OrderEvents.DispatchRequestPayload req) {
        Order order = orderRepository.findByIdForUpdate(req.orderId()).orElse(null);
        if (order == null || order.getStatus() != OrderStatus.READY || order.getAssignedRider() != null) {
            return;
        }

        Instant now = Instant.now();
        if (offerRepository.existsActivePendingOffer(order.getId(), now)) {
            return; // Active offer already awaiting rider response
        }

        if (req.attemptNumber() > maxAttempts) {
            order.setDelayReason(DelayReason.RIDER_UNAVAILABLE);
            orderRepository.save(order);
            sendToDlq(req, "Exhausted max dispatch attempts (" + maxAttempts + ")");
            return;
        }

        Set<Long> excluded = new HashSet<>();
        if (req.excludedRiderIds() != null) {
            excluded.addAll(req.excludedRiderIds());
        }
        excluded.addAll(offerRepository.findOfferedRiderIdsForOrder(order.getId()));

        long freeRiders = riderRepository.countOnlineWithSpareCapacity();
        long pendingReady = orderRepository.countByStatusAndAssignedRiderIsNull(OrderStatus.READY);
        double radiusKm = policies.effectiveSearchRadiusKm(req.attemptNumber(), pendingReady, freeRiders);

        List<LocationDtos.NearbyRider> nearby = geoRepository.findOnlineNearby(
                req.restaurantLat(), req.restaurantLng(), radiusKm, 150);

        // Batch-load candidate riders and riders who already have a pending offer (eliminates N+1!)
        List<Long> candidateIds = nearby.stream()
                .map(LocationDtos.NearbyRider::riderId)
                .filter(id -> !excluded.contains(id))
                .toList();
        Map<Long, Rider> ridersById = new HashMap<>();
        if (!candidateIds.isEmpty()) {
            for (Rider r : riderRepository.findAllById(candidateIds)) {
                ridersById.put(r.getId(), r);
            }
        }
        Set<Long> ridersWithPending = new HashSet<>(offerRepository.findRiderIdsWithActivePendingOffer(now));

        Rider chosen = null;
        double chosenDist = 0.0;
        boolean chosenBatched = false;

        // Pass 1: nearest idle rider with ZERO pending offers (anti-pileup fairness!)
        // Pass 2: eligible batchable rider carrying 1 active order with no pending offer (Bonus B1)
        // Pass 3: nearest idle rider (fallback)
        // Pass 4: eligible batchable rider (fallback)
        List<Rider> idleWithPending = new ArrayList<>();
        List<Rider> batchCandidates = new ArrayList<>();
        Map<Long, Double> distMap = new HashMap<>();

        for (LocationDtos.NearbyRider candidate : nearby) {
            if (excluded.contains(candidate.riderId())) {
                continue;
            }
            Rider r = ridersById.get(candidate.riderId());
            if (r == null || !r.hasSpareCapacity()) continue;

            distMap.put(r.getId(), candidate.distanceKm());
            if (r.getActiveOrdersCount() == 0) {
                if (!ridersWithPending.contains(r.getId())) {
                    chosen = r;
                    chosenDist = candidate.distanceKm();
                    chosenBatched = false;
                    break;
                } else {
                    idleWithPending.add(r);
                }
            } else if (policies.canBatchWithActiveOrder(order, r)) {
                batchCandidates.add(r);
            }
        }

        if (chosen == null && !batchCandidates.isEmpty()) {
            for (Rider r : batchCandidates) {
                if (!ridersWithPending.contains(r.getId())) {
                    chosen = r;
                    chosenDist = distMap.getOrDefault(r.getId(), 0.0);
                    chosenBatched = true;
                    break;
                }
            }
        }
        if (chosen == null && !idleWithPending.isEmpty()) {
            chosen = idleWithPending.get(0);
            chosenDist = distMap.getOrDefault(chosen.getId(), 0.0);
            chosenBatched = false;
        }
        if (chosen == null && !batchCandidates.isEmpty()) {
            chosen = batchCandidates.get(0);
            chosenDist = distMap.getOrDefault(chosen.getId(), 0.0);
            chosenBatched = true;
        }

        if (chosen == null) {
            DelayReason reason = offerRepository.countByOrderIdAndStatus(order.getId(), DispatchOffer.Status.EXPIRED) > 0
                    ? DelayReason.OFFER_EXPIRED_CHURN
                    : DelayReason.RIDER_UNAVAILABLE;
            order.setDelayReason(reason);
            orderRepository.save(order);
            sendToDlq(req, "No eligible online rider within " + radiusKm + " km");
            log.info("No eligible rider found for order #{} within {} km (attempt {})",
                    order.getId(), radiusKm, req.attemptNumber());
            return;
        }

        Instant expiresAt = now.plusSeconds(offerTimeoutSeconds);
        DispatchOffer offer = offerRepository.saveAndFlush(new DispatchOffer(
                order.getId(), chosen.getId(), req.attemptNumber(),
                chosenDist, chosenBatched, now, expiresAt
        ));

        try {
            redisTemplate.opsForZSet().add(OFFER_DEADLINES_ZSET, String.valueOf(offer.getId()),
                    expiresAt.toEpochMilli());
        } catch (Exception ex) {
            log.warn("Redis deadline ZSET insert failed for offer #{}; DB fallback sweeper will handle it", offer.getId());
        }

        pushOfferToRiderWs(chosen.getId(), offer);
        log.info("Offered order #{} to rider #{} (offer #{}, dist={} km, batched={}, expires={})",
                order.getId(), chosen.getId(), offer.getId(),
                String.format("%.2f", chosenDist), chosenBatched, expiresAt);
    }

    /**
     * Atomic rider acceptance enforcing ALL 5 invariants inside one transaction:
     *  1) Offer exists and belongs to riderId
     *  2) Offer is PENDING
     *  3) Server UTC clock <= offer.expires_at (commits EXPIRED in REQUIRES_NEW if late!)
     *  4) Order still READY & unassigned (locked first to avoid deadlocks)
     *  5) Rider has active_orders_count < max_capacity (atomic conditional UPDATE + DB CHECK)
     */
    @Transactional
    public DispatchDtos.AcceptOfferResponse acceptOffer(Long riderId, Long offerId) {
        DispatchOffer peek = offerRepository.findById(offerId)
                .orElseThrow(() -> new ApiException(ErrorCode.OFFER_NOT_FOUND, "Offer #" + offerId + " not found"));

        if (!peek.getRiderId().equals(riderId)) {
            throw new ApiException(ErrorCode.OFFER_OWNERSHIP_MISMATCH,
                    "Offer #" + offerId + " does not belong to rider #" + riderId);
        }

        // Deterministic lock order: ORDER -> RIDER -> OFFER
        Order order = orderRepository.findByIdForUpdate(peek.getOrderId())
                .orElseThrow(() -> new ApiException(ErrorCode.ORDER_NOT_FOUND, "Order not found"));
        Rider rider = riderRepository.findByIdForUpdate(riderId)
                .orElseThrow(() -> new ApiException(ErrorCode.RIDER_NOT_FOUND, "Rider not found"));
        DispatchOffer offer = offerRepository.findByIdForUpdate(offerId)
                .orElseThrow(() -> new ApiException(ErrorCode.OFFER_NOT_FOUND, "Offer not found"));

        Instant now = Instant.now();

        if (offer.getStatus() == DispatchOffer.Status.EXPIRED) {
            throw new ApiException(ErrorCode.OFFER_EXPIRED,
                    "Offer #" + offerId + " has already expired and cannot be accepted");
        }
        if (offer.getStatus() != DispatchOffer.Status.PENDING) {
            throw new ApiException(ErrorCode.OFFER_ALREADY_PROCESSED,
                    "Offer #" + offerId + " is no longer pending (status: " + offer.getStatus() + ")");
        }
        if (now.isAfter(offer.getExpiresAt())) {
            // Persist EXPIRED outside the throwing transaction so it is never rolled back!
            markOfferExpiredRequiresNew(offerId, now);
            throw new ApiException(ErrorCode.OFFER_EXPIRED,
                    "Offer #" + offerId + " expired at " + offer.getExpiresAt() + " (30-second window elapsed)");
        }
        if (order.getStatus() != OrderStatus.READY || order.getAssignedRider() != null
                || assignmentRepository.existsByOrderId(order.getId())) {
            throw new ApiException(ErrorCode.ORDER_ALREADY_ASSIGNED,
                    "Order #" + order.getId() + " is already assigned or no longer READY");
        }

        // Atomic conditional increment guarding capacity even under extreme contention
        int updated = riderRepository.tryIncrementActiveOrders(rider.getId());
        if (updated != 1) {
            throw new ApiException(ErrorCode.RIDER_CAPACITY_EXCEEDED,
                    "Rider #" + rider.getId() + " has reached max capacity (" + rider.getMaxCapacity() + ")");
        }

        offer.setStatus(DispatchOffer.Status.ACCEPTED);
        offer.setRespondedAt(now);
        offerRepository.save(offer);
        offerRepository.cancelOtherPendingOffers(order.getId(), offer.getId(), now);

        order.setAssignedRider(rider);
        order.setDelayReason(DelayReason.NONE);
        order.setUpdatedAt(now);
        orderRepository.save(order);

        assignmentRepository.save(new OrderAssignment(order.getId(), rider.getId(), offer.getId(), offer.isBatched()));
        historyRepository.save(new OrderStatusHistory(
                order.getId(), order.getStatus(), order.getStatus(),
                rider.getUser().getId(), "RIDER",
                "Assigned to rider #" + rider.getId() + (offer.isBatched() ? " (batched)" : "")
        ));

        try {
            redisTemplate.opsForZSet().remove(OFFER_DEADLINES_ZSET, String.valueOf(offer.getId()));
        } catch (Exception ignored) {}

        Rider refreshed = riderRepository.findById(rider.getId()).orElse(rider);
        // If rider just hit max capacity, immediately cancel & re-dispatch their other pending offers
        if (!refreshed.hasSpareCapacity()) {
            List<DispatchOffer> extra = offerRepository.findPendingOffersToReassignForFullRider(rider.getId(), now);
            for (DispatchOffer other : extra) {
                other.setStatus(DispatchOffer.Status.CANCELLED);
                other.setRespondedAt(now);
                offerRepository.save(other);
                try {
                    redisTemplate.opsForZSet().remove(OFFER_DEADLINES_ZSET, String.valueOf(other.getId()));
                } catch (Exception ignored) {}
                queueRetryForOrder(other.getOrderId(), other.getAttemptNumber() + 1, now);
            }
        }
        return new DispatchDtos.AcceptOfferResponse(
                offer.getId(),
                order.getId(),
                rider.getId(),
                DispatchOffer.Status.ACCEPTED.name(),
                refreshed.getActiveOrdersCount(),
                refreshed.getMaxCapacity(),
                offer.isBatched()
        );
    }

    @Transactional
    public void handleExpiredOfferAndRetry(Long offerId) {
        Instant now = Instant.now();
        int expired = offerRepository.expireIfOverdue(offerId, now);
        if (expired == 0) {
            return;
        }
        DispatchOffer offer = offerRepository.findById(offerId).orElse(null);
        if (offer == null) return;

        queueRetryForOrder(offer.getOrderId(), offer.getAttemptNumber() + 1, now);
    }

    private void queueRetryForOrder(Long orderId, int nextAttempt, Instant now) {
        Order order = orderRepository.findDetailedById(orderId).orElse(null);
        if (order == null || order.getStatus() != OrderStatus.READY || order.getAssignedRider() != null) {
            return;
        }

        List<Long> tried = offerRepository.findOfferedRiderIdsForOrder(order.getId());
        OrderEvents.DispatchRequestPayload retryPayload = new OrderEvents.DispatchRequestPayload(
                order.getId(),
                order.getRestaurant().getId(),
                order.getRestaurant().getLatitude(),
                order.getRestaurant().getLongitude(),
                order.getDeliveryLat(),
                order.getDeliveryLng(),
                nextAttempt,
                tried,
                now
        );
        try {
            kafkaTemplate.send(dispatchTopic, String.valueOf(order.getId()),
                    objectMapper.writeValueAsString(retryPayload));
            log.info("Queued dispatch retry attempt #{} for order #{}", nextAttempt, order.getId());
        } catch (Exception ex) {
            log.error("Failed publishing retry event for order #{}: {}", order.getId(), ex.getMessage());
        }
    }

    @EventListener
    @Transactional
    public void onOrderTerminal(OrderEvents.OrderTerminalEvent event) {
        Instant now = Instant.now();
        offerRepository.cancelAllPendingForOrder(event.orderId(), now);

        assignmentRepository.findByOrderId(event.orderId()).ifPresent(assign -> {
            if (assign.getReleasedAt() == null) {
                assign.setReleasedAt(now);
                assignmentRepository.save(assign);
                riderRepository.tryDecrementActiveOrders(assign.getRiderId());
            }
        });
    }

    @Transactional(readOnly = true)
    public DispatchDtos.RiderOffersResponse getActiveOffers(Long riderId) {
        Instant now = Instant.now();
        List<DispatchDtos.RiderOfferItem> items = offerRepository.findActivePendingForRider(riderId, now).stream()
                .map(o -> new DispatchDtos.RiderOfferItem(o.getId(), o.getOrderId()))
                .toList();
        return new DispatchDtos.RiderOffersResponse(items);
    }

    @Transactional(readOnly = true)
    public List<DispatchDtos.DetailedRiderOfferItem> getDetailedActiveOffers(Long riderId) {
        Instant now = Instant.now();
        return offerRepository.findActivePendingForRider(riderId, now).stream()
                .map(o -> {
                    Order ord = orderRepository.findDetailedById(o.getOrderId()).orElse(null);
                    return new DispatchDtos.DetailedRiderOfferItem(
                            o.getId(), o.getOrderId(), o.getRiderId(),
                            o.getAttemptNumber(), o.getDistanceKm(), o.isBatched(),
                            o.getStatus().name(), o.getOfferedAt(), o.getExpiresAt(),
                            ord != null ? ord.getRestaurant().getName() : "Restaurant",
                            ord != null ? ord.getRestaurant().getLatitude() : 0.0,
                            ord != null ? ord.getRestaurant().getLongitude() : 0.0,
                            ord != null ? ord.getDeliveryLat() : 0.0,
                            ord != null ? ord.getDeliveryLng() : 0.0
                    );
                })
                .toList();
    }

    private void markOfferExpiredRequiresNew(Long offerId, Instant now) {
        OrderEvents.DispatchRequestPayload retryPayload = requiresNewTx.execute(status -> {
            offerRepository.expireIfOverdue(offerId, now);
            try {
                redisTemplate.opsForZSet().remove(OFFER_DEADLINES_ZSET, String.valueOf(offerId));
            } catch (Exception ignored) {}

            DispatchOffer offer = offerRepository.findById(offerId).orElse(null);
            if (offer == null) return null;
            Order order = orderRepository.findDetailedById(offer.getOrderId()).orElse(null);
            if (order == null || order.getStatus() != OrderStatus.READY || order.getAssignedRider() != null) {
                return null;
            }
            List<Long> tried = offerRepository.findOfferedRiderIdsForOrder(order.getId());
            return new OrderEvents.DispatchRequestPayload(
                    order.getId(),
                    order.getRestaurant().getId(),
                    order.getRestaurant().getLatitude(),
                    order.getRestaurant().getLongitude(),
                    order.getDeliveryLat(),
                    order.getDeliveryLng(),
                    offer.getAttemptNumber() + 1,
                    tried,
                    now
            );
        });
        if (retryPayload != null) {
            try {
                kafkaTemplate.send(dispatchTopic, String.valueOf(retryPayload.orderId()),
                        objectMapper.writeValueAsString(retryPayload));
                log.info("Late accept on expired offer #{}; queued retry attempt #{} for order #{}",
                        offerId, retryPayload.attemptNumber(), retryPayload.orderId());
            } catch (Exception ex) {
                log.error("Failed publishing retry event after late accept for order #{}: {}",
                        retryPayload.orderId(), ex.getMessage());
            }
        }
    }

    private void sendToDlq(OrderEvents.DispatchRequestPayload req, String reason) {
        try {
            Map<String, Object> dlq = new LinkedHashMap<>();
            dlq.put("reason", reason);
            dlq.put("request", req);
            dlq.put("failedAt", Instant.now().toString());
            kafkaTemplate.send(dispatchDlqTopic, String.valueOf(req.orderId()),
                    objectMapper.writeValueAsString(dlq));
        } catch (Exception ex) {
            log.error("Failed emitting dispatch DLQ message for order #{}: {}", req.orderId(), ex.getMessage());
        }
    }

    private void pushOfferToRiderWs(Long riderId, DispatchOffer offer) {
        try {
            wsTemplate.convertAndSend("/topic/riders/" + riderId + "/offers",
                    Map.of("offer_id", offer.getId(), "order_id", offer.getOrderId(),
                            "expires_at", offer.getExpiresAt().toString(),
                            "distance_km", offer.getDistanceKm(),
                            "is_batched", offer.isBatched()));
        } catch (Exception ignored) {}
    }
}
