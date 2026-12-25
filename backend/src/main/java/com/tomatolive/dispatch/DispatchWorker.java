package com.tomatolive.dispatch;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.order.OrderEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * 1) Consumes OrderReady / DispatchRetry events asynchronously from Kafka (never blocks HTTP).
 * 2) Dual-mode 30-second offer expiry sweeper:
 *    - Fast path: Redis ZSET deadline wheel (`dispatch:offer_deadlines`)
 *    - Crash-safe fallback: PostgreSQL `FOR UPDATE SKIP LOCKED` sweep
 */
@Component
public class DispatchWorker {

    private static final Logger log = LoggerFactory.getLogger(DispatchWorker.class);

    private final DispatchService dispatchService;
    private final DispatchOfferRepository offerRepository;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public DispatchWorker(DispatchService dispatchService,
                          DispatchOfferRepository offerRepository,
                          StringRedisTemplate redisTemplate,
                          ObjectMapper objectMapper) {
        this.dispatchService = dispatchService;
        this.offerRepository = offerRepository;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(topics = "${tomato.kafka.topics.dispatch}", groupId = "tomato-dispatch-workers")
    public void onDispatchRequested(String rawJson) {
        try {
            OrderEvents.DispatchRequestPayload req =
                    objectMapper.readValue(rawJson, OrderEvents.DispatchRequestPayload.class);
            dispatchService.processDispatchRequest(req);
        } catch (Exception ex) {
            log.error("Dispatch worker failed processing message {}: {}", rawJson, ex.getMessage(), ex);
        }
    }

    @Scheduled(fixedDelayString = "${tomato.dispatch.offer-sweep-ms:1000}")
    public void sweepRedisDeadlines() {
        try {
            long nowMs = Instant.now().toEpochMilli();
            Set<String> due = redisTemplate.opsForZSet()
                    .rangeByScore(DispatchService.OFFER_DEADLINES_ZSET, Double.NEGATIVE_INFINITY, nowMs, 0, 50);
            if (due == null || due.isEmpty()) {
                return;
            }
            for (String offerIdStr : due) {
                Long removed = redisTemplate.opsForZSet()
                        .remove(DispatchService.OFFER_DEADLINES_ZSET, offerIdStr);
                if (removed != null && removed > 0) {
                    dispatchService.handleExpiredOfferAndRetry(Long.parseLong(offerIdStr));
                }
            }
        } catch (Exception ex) {
            log.debug("Redis deadline sweep skipped: {}", ex.getMessage());
        }
    }

    @Scheduled(fixedDelay = 5000)
    @Transactional
    public void sweepPostgresFallback() {
        try {
            List<DispatchOffer> overdue = offerRepository.claimExpiredBatch(Instant.now());
            for (DispatchOffer offer : overdue) {
                dispatchService.handleExpiredOfferAndRetry(offer.getId());
            }
        } catch (Exception ex) {
            log.debug("Postgres fallback expiry sweep skipped: {}", ex.getMessage());
        }
    }
}
