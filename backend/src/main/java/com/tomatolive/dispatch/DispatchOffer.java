package com.tomatolive.dispatch;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "dispatch_offers")
public class DispatchOffer {

    public enum Status { PENDING, ACCEPTED, EXPIRED, REJECTED, CANCELLED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_id", nullable = false)
    private Long orderId;

    @Column(name = "rider_id", nullable = false)
    private Long riderId;

    @Column(name = "attempt_number", nullable = false)
    private int attemptNumber = 1;

    @Column(name = "distance_km", nullable = false)
    private double distanceKm;

    @Column(name = "is_batched", nullable = false)
    private boolean batched = false;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private Status status = Status.PENDING;

    @Column(name = "offered_at", nullable = false)
    private Instant offeredAt = Instant.now();

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "responded_at")
    private Instant respondedAt;

    public DispatchOffer() {}

    public DispatchOffer(Long orderId, Long riderId, int attemptNumber,
                         double distanceKm, boolean batched, Instant offeredAt, Instant expiresAt) {
        this.orderId = orderId;
        this.riderId = riderId;
        this.attemptNumber = attemptNumber;
        this.distanceKm = distanceKm;
        this.batched = batched;
        this.status = Status.PENDING;
        this.offeredAt = offeredAt;
        this.expiresAt = expiresAt;
    }

    public Long getId() { return id; }
    public Long getOrderId() { return orderId; }
    public Long getRiderId() { return riderId; }
    public int getAttemptNumber() { return attemptNumber; }
    public double getDistanceKm() { return distanceKm; }
    public boolean isBatched() { return batched; }
    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }
    public Instant getOfferedAt() { return offeredAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getRespondedAt() { return respondedAt; }
    public void setRespondedAt(Instant respondedAt) { this.respondedAt = respondedAt; }
}
