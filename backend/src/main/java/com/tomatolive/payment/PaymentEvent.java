package com.tomatolive.payment;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "payment_events")
public class PaymentEvent {

    @Id
    @Column(name = "event_id", length = 128)
    private String eventId;

    @Column(name = "event_type", nullable = false, length = 64)
    private String eventType;

    @Column(name = "order_id", nullable = false)
    private Long orderId;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(name = "signature_timestamp", nullable = false)
    private long signatureTimestamp;

    @Column(name = "payload_hash", nullable = false, length = 64)
    private String payloadHash;

    @Column(name = "processing_status", nullable = false, length = 24)
    private String processingStatus;

    @Column(name = "processed_at", nullable = false)
    private Instant processedAt = Instant.now();

    public PaymentEvent() {}

    public PaymentEvent(String eventId, String eventType, Long orderId, BigDecimal amount,
                        long signatureTimestamp, String payloadHash, String processingStatus) {
        this.eventId = eventId;
        this.eventType = eventType;
        this.orderId = orderId;
        this.amount = amount;
        this.signatureTimestamp = signatureTimestamp;
        this.payloadHash = payloadHash;
        this.processingStatus = processingStatus;
        this.processedAt = Instant.now();
    }

    public String getEventId() { return eventId; }
    public String getEventType() { return eventType; }
    public Long getOrderId() { return orderId; }
    public BigDecimal getAmount() { return amount; }
    public long getSignatureTimestamp() { return signatureTimestamp; }
    public String getPayloadHash() { return payloadHash; }
    public String getProcessingStatus() { return processingStatus; }
    public Instant getProcessedAt() { return processedAt; }
}
