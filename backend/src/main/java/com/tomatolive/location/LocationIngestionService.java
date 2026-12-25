package com.tomatolive.location;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.auth.SecurityUtils;
import com.tomatolive.auth.UserPrincipal;
import com.tomatolive.common.exception.ApiException;
import com.tomatolive.common.exception.ErrorCode;
import com.tomatolive.common.util.GeoMath;
import com.tomatolive.user.RiderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * High-throughput location ingestion:
 * Writes directly to Redis GEO + ZSET heartbeat pipeline (zero sync PostgreSQL writes),
 * then emits an async Kafka event for ETA recalculation, live tracking fan-out, and batched persistence.
 */
@Service
public class LocationIngestionService {

    private static final Logger log = LoggerFactory.getLogger(LocationIngestionService.class);

    private final RiderGeoRepository geoRepository;
    private final RiderRepository riderRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;
    private final String locationTopic;

    public LocationIngestionService(RiderGeoRepository geoRepository,
                                    RiderRepository riderRepository,
                                    KafkaTemplate<String, String> kafkaTemplate,
                                    ObjectMapper objectMapper,
                                    @Value("${tomato.kafka.topics.location}") String locationTopic) {
        this.geoRepository = geoRepository;
        this.riderRepository = riderRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
        this.locationTopic = locationTopic;
    }

    public LocationDtos.LocationUpdateResponse ingest(Long riderId,
                                                      LocationDtos.LocationUpdateRequest req,
                                                      UserPrincipal principal) {
        SecurityUtils.requireRiderSelfOrAdmin(principal, riderId);
        GeoMath.validateCoordinates(req.latitude(), req.longitude());

        if (!riderRepository.existsById(riderId)) {
            throw new ApiException(ErrorCode.RIDER_NOT_FOUND, "Rider #" + riderId + " not found");
        }

        Instant now = Instant.now();
        double smoothedSpeed = geoRepository.upsertLocation(
                riderId, req.latitude(), req.longitude(), req.speedKmh(), now.toEpochMilli());

        try {
            String payload = objectMapper.writeValueAsString(new LocationDtos.RiderLocationKafkaEvent(
                    riderId, req.latitude(), req.longitude(), smoothedSpeed, now));
            kafkaTemplate.send(locationTopic, String.valueOf(riderId), payload);
        } catch (Exception ex) {
            log.warn("Async Kafka location emit failed for rider {}: {}", riderId, ex.getMessage());
        }

        return new LocationDtos.LocationUpdateResponse(riderId, req.latitude(), req.longitude(), true, now);
    }
}
