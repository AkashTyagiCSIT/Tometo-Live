package com.tomatolive.location;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

public final class LocationDtos {
    private LocationDtos() {}

    public record LocationUpdateRequest(
            @NotNull @JsonAlias({"lat"}) Double latitude,
            @NotNull @JsonAlias({"lng", "lon"}) Double longitude,
            Double speedKmh
    ) {}

    public record LocationUpdateResponse(
            Long riderId,
            double latitude,
            double longitude,
            boolean online,
            Instant recordedAt
    ) {}

    public record NearbyRider(
            Long riderId,
            double distanceKm,
            double latitude,
            double longitude
    ) {}

    public record RiderLocationState(
            Long riderId,
            double latitude,
            double longitude,
            double speedKmh,
            long lastPingEpochMs,
            boolean online
    ) {}

    public record RiderLocationKafkaEvent(
            Long riderId,
            double latitude,
            double longitude,
            double speedKmh,
            Instant recordedAt
    ) {}
}
