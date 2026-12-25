package com.tomatolive.payment;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;

public final class PaymentDtos {
    private PaymentDtos() {}

    public record WebhookPayload(
            String id,
            String type,
            WebhookData data
    ) {}

    public record WebhookData(
            @JsonProperty("order_id") Long orderId,
            BigDecimal amount
    ) {}

    public record WebhookAckResponse(
            boolean received,
            String eventId,
            Long orderId,
            String paymentStatus
    ) {}
}
