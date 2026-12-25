package com.tomatolive.tracking;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Dual-protocol Real-Time Tracking Gateway:
 *  - Primary contract: Server-Sent Events (SSE) at GET /api/orders/{id}/track
 *  - Alternative/UI: STOMP WebSocket at /ws -> /topic/orders/{id}
 *  - Horizontal scale: Redis Pub/Sub channel bridges multiple backend instances
 */
@Component
public class TrackingGateway implements MessageListener {

    private static final Logger log = LoggerFactory.getLogger(TrackingGateway.class);
    public static final String TRACKING_CHANNEL = "tracking:events";

    private final Map<Long, List<SseEmitter>> emittersByOrder = new ConcurrentHashMap<>();
    private final SimpMessagingTemplate wsTemplate;
    private final StringRedisTemplate redisTemplate;
    private final RedisMessageListenerContainer listenerContainer;
    private final ObjectMapper objectMapper;

    public TrackingGateway(SimpMessagingTemplate wsTemplate,
                           StringRedisTemplate redisTemplate,
                           RedisMessageListenerContainer listenerContainer,
                           ObjectMapper objectMapper) {
        this.wsTemplate = wsTemplate;
        this.redisTemplate = redisTemplate;
        this.listenerContainer = listenerContainer;
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    void subscribe() {
        try {
            listenerContainer.addMessageListener(this, new ChannelTopic(TRACKING_CHANNEL));
        } catch (Exception ex) {
            log.warn("Could not subscribe to Redis tracking channel: {}", ex.getMessage());
        }
    }

    public SseEmitter register(Long orderId, TrackingEvent initialSnapshot) {
        SseEmitter emitter = new SseEmitter(30 * 60 * 1000L); // 30 minutes
        emittersByOrder.computeIfAbsent(orderId, k -> new CopyOnWriteArrayList<>()).add(emitter);

        Runnable cleanup = () -> removeEmitter(orderId, emitter);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(e -> cleanup.run());

        if (initialSnapshot != null) {
            sendSafe(orderId, emitter, initialSnapshot);
        }
        return emitter;
    }

    public void publish(TrackingEvent event) {
        try {
            String json = objectMapper.writeValueAsString(event);
            redisTemplate.convertAndSend(TRACKING_CHANNEL, json);
        } catch (Exception ex) {
            // Fallback to local fan-out if Redis Pub/Sub is briefly unavailable
            log.debug("Redis Pub/Sub publish failed; delivering locally: {}", ex.getMessage());
            deliverLocally(event);
        }
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        try {
            TrackingEvent event = objectMapper.readValue(message.getBody(), TrackingEvent.class);
            deliverLocally(event);
        } catch (Exception ex) {
            log.warn("Failed deserializing tracking Pub/Sub event: {}", ex.getMessage());
        }
    }

    private void deliverLocally(TrackingEvent event) {
        // 1) WebSocket STOMP broadcast
        try {
            wsTemplate.convertAndSend("/topic/orders/" + event.orderId(), event);
        } catch (Exception ignored) {}

        // 2) SSE broadcast
        List<SseEmitter> list = emittersByOrder.get(event.orderId());
        if (list == null || list.isEmpty()) {
            return;
        }
        for (SseEmitter emitter : list) {
            sendSafe(event.orderId(), emitter, event);
        }
    }

    @Scheduled(fixedDelay = 15_000)
    public void sendHeartbeats() {
        emittersByOrder.forEach((orderId, list) -> {
            for (SseEmitter emitter : list) {
                try {
                    emitter.send(SseEmitter.event().comment("keepalive"));
                } catch (IOException ex) {
                    removeEmitter(orderId, emitter);
                }
            }
        });
    }

    private void sendSafe(Long orderId, SseEmitter emitter, TrackingEvent event) {
        try {
            emitter.send(SseEmitter.event()
                    .name("tracking")
                    .id(String.valueOf(event.updatedAt().toEpochMilli()))
                    .data(event));
        } catch (Exception ex) {
            removeEmitter(orderId, emitter);
        }
    }

    private void removeEmitter(Long orderId, SseEmitter emitter) {
        List<SseEmitter> list = emittersByOrder.get(orderId);
        if (list != null) {
            list.remove(emitter);
            if (list.isEmpty()) {
                emittersByOrder.remove(orderId, list);
            }
        }
    }
}
