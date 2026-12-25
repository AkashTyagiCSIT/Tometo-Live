package com.tomatolive.location;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.user.RiderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 1) Persists throttled location breadcrumbs & last_location_at to PostgreSQL from Kafka.
 * 2) Sweeps riders silent for >60 seconds offline across both Redis GEO and PostgreSQL.
 */
@Component
public class LocationMaintenanceJobs {

    private static final Logger log = LoggerFactory.getLogger(LocationMaintenanceJobs.class);

    private final RiderGeoRepository geoRepository;
    private final RiderRepository riderRepository;
    private final RiderLocationHistoryRepository historyRepository;
    private final ObjectMapper objectMapper;
    private final long offlineSeconds;

    // Throttle DB breadcrumb writes to ~1 per 15s per rider to cut Postgres write amplification
    private final Map<Long, Long> lastPersistedMs = new ConcurrentHashMap<>();

    public LocationMaintenanceJobs(RiderGeoRepository geoRepository,
                                   RiderRepository riderRepository,
                                   RiderLocationHistoryRepository historyRepository,
                                   ObjectMapper objectMapper,
                                   @Value("${tomato.dispatch.rider-offline-seconds:60}") long offlineSeconds) {
        this.geoRepository = geoRepository;
        this.riderRepository = riderRepository;
        this.historyRepository = historyRepository;
        this.objectMapper = objectMapper;
        this.offlineSeconds = offlineSeconds;
    }

    @KafkaListener(topics = "${tomato.kafka.topics.location}", groupId = "tomato-location-persist")
    @Transactional
    public void consumeLocationForPersistence(String rawJson) {
        try {
            LocationDtos.RiderLocationKafkaEvent evt =
                    objectMapper.readValue(rawJson, LocationDtos.RiderLocationKafkaEvent.class);
            long nowMs = evt.recordedAt().toEpochMilli();
            Long prevMs = lastPersistedMs.get(evt.riderId());
            if (prevMs != null && (nowMs - prevMs) < 15_000L) {
                return; // Hot path stays strictly in Redis
            }
            lastPersistedMs.put(evt.riderId(), nowMs);
            riderRepository.updateLastLocation(evt.riderId(), evt.latitude(), evt.longitude(), evt.recordedAt());
            historyRepository.save(new RiderLocationHistory(
                    evt.riderId(), evt.latitude(), evt.longitude(), evt.speedKmh(), evt.recordedAt()));
        } catch (Exception ex) {
            log.warn("Failed persisting rider location event: {}", ex.getMessage());
        }
    }

    @Scheduled(fixedDelayString = "${tomato.dispatch.offline-sweep-ms:5000}")
    @Transactional
    public void sweepOfflineRiders() {
        try {
            Instant now = Instant.now();
            List<Long> expired = geoRepository.removeExpiredRiders(now.toEpochMilli());
            int dbUpdated = riderRepository.markOfflineBefore(now.minusSeconds(offlineSeconds));
            if (!expired.isEmpty() || dbUpdated > 0) {
                log.info("Offline sweeper evicted {} riders from Redis GEO and marked {} offline in DB",
                        expired.size(), dbUpdated);
            }
        } catch (Exception ex) {
            log.warn("Offline rider sweep skipped: {}", ex.getMessage());
        }
    }
}
