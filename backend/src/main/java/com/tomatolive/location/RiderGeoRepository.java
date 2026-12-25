package com.tomatolive.location;

import com.tomatolive.common.util.GeoMath;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.geo.*;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;

/**
 * High-frequency geospatial store backed by Redis:
 *  - GEO key `riders:geo` stores live coordinates for O(log N + M) radius queries
 *  - ZSET `riders:heartbeat` tracks epochMs of last ping for exact 60s offline detection
 *  - HASH `rider:state:{id}` stores latest lat/lng/EMA-smoothed speed
 */
@Repository
public class RiderGeoRepository {

    private static final Logger log = LoggerFactory.getLogger(RiderGeoRepository.class);

    public static final String GEO_KEY = "riders:geo";
    public static final String HEARTBEAT_KEY = "riders:heartbeat";
    private static final String STATE_PREFIX = "rider:state:";

    private final StringRedisTemplate redisTemplate;
    private final long offlineThresholdMs;

    public RiderGeoRepository(StringRedisTemplate redisTemplate,
                              @Value("${tomato.dispatch.rider-offline-seconds:60}") long offlineSeconds) {
        this.redisTemplate = redisTemplate;
        this.offlineThresholdMs = offlineSeconds * 1000L;
    }

    /**
     * Pipeline GEOADD + ZADD heartbeat + HSET metadata in a single Redis round-trip.
     * Returns smoothed speed in km/h (EMA).
     */
    public double upsertLocation(Long riderId, double lat, double lng, Double reportedSpeedKmh, long nowMs) {
        double smoothedSpeed = computeEmaSpeed(riderId, lat, lng, reportedSpeedKmh, nowMs);
        String member = String.valueOf(riderId);
        byte[] geoKey = GEO_KEY.getBytes(StandardCharsets.UTF_8);
        byte[] hbKey = HEARTBEAT_KEY.getBytes(StandardCharsets.UTF_8);
        byte[] stateKey = (STATE_PREFIX + riderId).getBytes(StandardCharsets.UTF_8);
        byte[] memberBytes = member.getBytes(StandardCharsets.UTF_8);

        redisTemplate.executePipelined((RedisCallback<Object>) conn -> {
            conn.geoCommands().geoAdd(geoKey, new Point(lng, lat), memberBytes);
            conn.zSetCommands().zAdd(hbKey, nowMs, memberBytes);
            Map<byte[], byte[]> hash = new HashMap<>();
            hash.put("lat".getBytes(StandardCharsets.UTF_8), String.valueOf(lat).getBytes(StandardCharsets.UTF_8));
            hash.put("lng".getBytes(StandardCharsets.UTF_8), String.valueOf(lng).getBytes(StandardCharsets.UTF_8));
            hash.put("speed".getBytes(StandardCharsets.UTF_8), String.valueOf(smoothedSpeed).getBytes(StandardCharsets.UTF_8));
            hash.put("ts".getBytes(StandardCharsets.UTF_8), String.valueOf(nowMs).getBytes(StandardCharsets.UTF_8));
            conn.hashCommands().hMSet(stateKey, hash);
            return null;
        });

        return smoothedSpeed;
    }

    public List<LocationDtos.NearbyRider> findOnlineNearby(double lat, double lng, double radiusKm, int limit) {
        long cutoffMs = Instant.now().toEpochMilli() - offlineThresholdMs;
        Circle circle = new Circle(new Point(lng, lat), new Distance(radiusKm, Metrics.KILOMETERS));
        RedisGeoCommands.GeoRadiusCommandArgs args = RedisGeoCommands.GeoRadiusCommandArgs.newGeoRadiusArgs()
                .includeDistance()
                .includeCoordinates()
                .sortAscending()
                .limit(Math.max(limit * 3, 50));

        GeoResults<RedisGeoCommands.GeoLocation<String>> results =
                redisTemplate.opsForGeo().radius(GEO_KEY, circle, args);
        if (results == null || results.getContent().isEmpty()) {
            return List.of();
        }

        List<LocationDtos.NearbyRider> online = new ArrayList<>();
        for (GeoResult<RedisGeoCommands.GeoLocation<String>> gr : results.getContent()) {
            String riderMember = gr.getContent().getName();
            Double score = redisTemplate.opsForZSet().score(HEARTBEAT_KEY, riderMember);
            if (score == null || score.longValue() < cutoffMs) {
                continue; // Strict 60s offline exclusion even before sweeper runs
            }
            Point p = gr.getContent().getPoint();
            double distKm = gr.getDistance() != null ? gr.getDistance().getValue() : 0.0;
            online.add(new LocationDtos.NearbyRider(
                    Long.parseLong(riderMember), distKm, p.getY(), p.getX()));
            if (online.size() >= limit) {
                break;
            }
        }
        return online;
    }

    public Optional<LocationDtos.RiderLocationState> getState(Long riderId) {
        Map<Object, Object> entries = redisTemplate.opsForHash().entries(STATE_PREFIX + riderId);
        if (entries.isEmpty()) {
            return Optional.empty();
        }
        try {
            double lat = Double.parseDouble(String.valueOf(entries.get("lat")));
            double lng = Double.parseDouble(String.valueOf(entries.get("lng")));
            double speed = entries.get("speed") != null ? Double.parseDouble(String.valueOf(entries.get("speed"))) : 22.0;
            long ts = Long.parseLong(String.valueOf(entries.get("ts")));
            boolean online = (Instant.now().toEpochMilli() - ts) <= offlineThresholdMs;
            return Optional.of(new LocationDtos.RiderLocationState(riderId, lat, lng, speed, ts, online));
        } catch (Exception ex) {
            log.warn("Failed reading Redis state for rider {}: {}", riderId, ex.getMessage());
            return Optional.empty();
        }
    }

    public List<Long> removeExpiredRiders(long nowMs) {
        long cutoff = nowMs - offlineThresholdMs;
        Set<String> stale = redisTemplate.opsForZSet().rangeByScore(HEARTBEAT_KEY, Double.NEGATIVE_INFINITY, cutoff);
        if (stale == null || stale.isEmpty()) {
            return List.of();
        }
        String[] members = stale.toArray(String[]::new);
        redisTemplate.opsForGeo().remove(GEO_KEY, members);
        redisTemplate.opsForZSet().remove(HEARTBEAT_KEY, (Object[]) members);

        List<Long> ids = new ArrayList<>(members.length);
        for (String m : members) {
            try {
                ids.add(Long.parseLong(m));
            } catch (NumberFormatException ignored) {}
        }
        return ids;
    }

    public long countOnline(long nowMs) {
        long cutoff = nowMs - offlineThresholdMs;
        Long count = redisTemplate.opsForZSet().count(HEARTBEAT_KEY, cutoff, Double.POSITIVE_INFINITY);
        return count == null ? 0L : count;
    }

    private double computeEmaSpeed(Long riderId, double lat, double lng, Double reportedSpeed, long nowMs) {
        if (reportedSpeed != null && reportedSpeed > 0) {
            return clampSpeed(reportedSpeed);
        }
        try {
            Map<Object, Object> prev = redisTemplate.opsForHash().entries(STATE_PREFIX + riderId);
            if (!prev.isEmpty() && prev.containsKey("lat") && prev.containsKey("lng") && prev.containsKey("ts")) {
                double prevLat = Double.parseDouble(String.valueOf(prev.get("lat")));
                double prevLng = Double.parseDouble(String.valueOf(prev.get("lng")));
                long prevTs = Long.parseLong(String.valueOf(prev.get("ts")));
                double prevSpeed = prev.containsKey("speed")
                        ? Double.parseDouble(String.valueOf(prev.get("speed"))) : 22.0;

                double dtHours = (nowMs - prevTs) / 3_600_000.0;
                if (dtHours > 0.0005 && dtHours < 0.05) {
                    double instSpeed = GeoMath.roadDistanceKm(prevLat, prevLng, lat, lng) / dtHours;
                    return clampSpeed(0.3 * instSpeed + 0.7 * prevSpeed);
                }
                return clampSpeed(prevSpeed);
            }
        } catch (Exception ignored) {}
        return 22.0; // Urban courier default speed (km/h)
    }

    private double clampSpeed(double kmh) {
        return Math.max(10.0, Math.min(45.0, kmh));
    }
}
