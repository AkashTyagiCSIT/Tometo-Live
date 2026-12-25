package com.tomatolive.dispatch;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "order_assignments")
public class OrderAssignment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_id", nullable = false, unique = true)
    private Long orderId;

    @Column(name = "rider_id", nullable = false)
    private Long riderId;

    @Column(name = "offer_id", nullable = false)
    private Long offerId;

    @Column(name = "is_batched", nullable = false)
    private boolean batched = false;

    @Column(name = "assigned_at", nullable = false)
    private Instant assignedAt = Instant.now();

    @Column(name = "released_at")
    private Instant releasedAt;

    public OrderAssignment() {}

    public OrderAssignment(Long orderId, Long riderId, Long offerId, boolean batched) {
        this.orderId = orderId;
        this.riderId = riderId;
        this.offerId = offerId;
        this.batched = batched;
        this.assignedAt = Instant.now();
    }

    public Long getId() { return id; }
    public Long getOrderId() { return orderId; }
    public Long getRiderId() { return riderId; }
    public Long getOfferId() { return offerId; }
    public boolean isBatched() { return batched; }
    public Instant getAssignedAt() { return assignedAt; }
    public Instant getReleasedAt() { return releasedAt; }
    public void setReleasedAt(Instant releasedAt) { this.releasedAt = releasedAt; }
}
