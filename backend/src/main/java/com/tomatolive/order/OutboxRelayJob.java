package com.tomatolive.order;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Transactional Outbox Relay:
 * Guarantees at-least-once publishing of order-ready dispatch and status events to Kafka
 * without coupling HTTP request latency to broker availability.
 */
@Component
public class OutboxRelayJob {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelayJob.class);
    private static final int MAX_RETRIES = 10;

    private final OutboxEventRepository outboxEventRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final int batchSize;

    public OutboxRelayJob(OutboxEventRepository outboxEventRepository,
                          KafkaTemplate<String, String> kafkaTemplate,
                          @Value("${tomato.dispatch.outbox-batch-size:50}") int batchSize) {
        this.outboxEventRepository = outboxEventRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${tomato.dispatch.outbox-relay-ms:250}")
    @Transactional
    public void relayPendingEvents() {
        List<OutboxEvent> batch = outboxEventRepository.findPendingBatch(PageRequest.of(0, batchSize));
        if (batch.isEmpty()) {
            return;
        }

        for (OutboxEvent event : batch) {
            try {
                kafkaTemplate.send(event.getTopic(), event.getAggregateId(), event.getPayload())
                        .get(3, TimeUnit.SECONDS);
                event.setStatus(OutboxEvent.Status.PUBLISHED);
                event.setPublishedAt(Instant.now());
            } catch (Exception ex) {
                int retries = event.getRetryCount() + 1;
                event.setRetryCount(retries);
                if (retries >= MAX_RETRIES) {
                    event.setStatus(OutboxEvent.Status.FAILED);
                    log.error("Outbox event {} permanently failed after {} retries: {}",
                            event.getId(), retries, ex.getMessage());
                } else {
                    log.warn("Outbox relay retry {} for event {}: {}", retries, event.getId(), ex.getMessage());
                }
            }
        }
    }
}
