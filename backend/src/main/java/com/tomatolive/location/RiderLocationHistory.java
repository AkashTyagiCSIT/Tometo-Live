package com.tomatolive.location;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "rider_location_history")
public class RiderLocationHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "rider_id", nullable = false)
    private Long riderId;

    @Column(nullable = false)
    private double latitude;

    @Column(nullable = false)
    private double longitude;

    @Column(name = "speed_kmh")
    private Double speedKmh;

    @Column(name = "recorded_at", nullable = false)
    private Instant recordedAt = Instant.now();

    public RiderLocationHistory() {}

    public RiderLocationHistory(Long riderId, double latitude, double longitude, Double speedKmh, Instant recordedAt) {
        this.riderId = riderId;
        this.latitude = latitude;
        this.longitude = longitude;
        this.speedKmh = speedKmh;
        this.recordedAt = recordedAt;
    }

    public Long getId() { return id; }
    public Long getRiderId() { return riderId; }
    public double getLatitude() { return latitude; }
    public double getLongitude() { return longitude; }
    public Double getSpeedKmh() { return speedKmh; }
    public Instant getRecordedAt() { return recordedAt; }
}
