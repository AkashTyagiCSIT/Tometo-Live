package com.tomatolive.support;

import com.tomatolive.order.DelayReason;
import com.tomatolive.order.OrderStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public final class SupportDtos {
    private SupportDtos() {}

    public record AskRequest(
            @NotNull Long orderId,
            @NotBlank @Size(max = 1000) String question
    ) {}

    public record AskResponse(
            Long orderId,
            OrderStatus actualStatus,
            DelayReason delayReason,
            String answer,
            List<String> toolCalls,
            Map<String, Object> dataSnapshot,
            String mode,
            Instant generatedAt
    ) {}
}
