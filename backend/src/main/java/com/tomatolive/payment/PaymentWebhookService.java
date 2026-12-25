package com.tomatolive.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.common.exception.ApiException;
import com.tomatolive.common.exception.ErrorCode;
import com.tomatolive.common.util.HashUtil;
import com.tomatolive.common.util.HmacVerifier;
import com.tomatolive.order.DelayReason;
import com.tomatolive.order.Order;
import com.tomatolive.order.OrderRepository;
import com.tomatolive.order.OrderService;
import com.tomatolive.order.PaymentStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;

@Service
public class PaymentWebhookService {

    private static final Logger log = LoggerFactory.getLogger(PaymentWebhookService.class);

    private final PaymentEventRepository paymentEventRepository;
    private final OrderRepository orderRepository;
    private final OrderService orderService;
    private final ObjectMapper objectMapper;
    private final String webhookSecret;
    private final long toleranceSeconds;

    public PaymentWebhookService(PaymentEventRepository paymentEventRepository,
                                 OrderRepository orderRepository,
                                 OrderService orderService,
                                 ObjectMapper objectMapper,
                                 @Value("${tomato.webhook.secret}") String webhookSecret,
                                 @Value("${tomato.webhook.tolerance-seconds:300}") long toleranceSeconds) {
        this.paymentEventRepository = paymentEventRepository;
        this.orderRepository = orderRepository;
        this.orderService = orderService;
        this.objectMapper = objectMapper;
        this.webhookSecret = webhookSecret;
        this.toleranceSeconds = toleranceSeconds;
    }

    @Transactional
    public PaymentDtos.WebhookAckResponse processWebhook(String signatureHeader, byte[] rawBody) {
        // 1. Cryptographic signature + timestamp skew check against untouched raw bytes
        HmacVerifier.VerificationResult verification = HmacVerifier.verify(
                signatureHeader, rawBody, webhookSecret, toleranceSeconds, Instant.now());
        if (!verification.valid()) {
            log.warn("Rejected webhook due to invalid signature: {}", verification.reason());
            throw new ApiException(ErrorCode.INVALID_WEBHOOK_SIGNATURE, verification.reason());
        }

        // 2. Parse JSON after authenticity verified
        PaymentDtos.WebhookPayload payload;
        try {
            payload = objectMapper.readValue(rawBody, PaymentDtos.WebhookPayload.class);
        } catch (Exception ex) {
            throw new ApiException(ErrorCode.BAD_REQUEST, "Malformed webhook JSON body");
        }

        if (payload.id() == null || payload.id().isBlank()
                || payload.type() == null || payload.type().isBlank()
                || payload.data() == null || payload.data().orderId() == null || payload.data().amount() == null) {
            throw new ApiException(ErrorCode.BAD_REQUEST,
                    "Webhook payload must include id, type, data.order_id, and data.amount");
        }

        // 3. Replay / duplicate check
        if (paymentEventRepository.existsById(payload.id())) {
            throw new ApiException(ErrorCode.DUPLICATE_WEBHOOK_EVENT,
                    "Webhook event '" + payload.id() + "' has already been processed");
        }

        // 4. Lock order and verify payment amount
        Order order = orderRepository.findByIdForUpdate(payload.data().orderId())
                .orElseThrow(() -> new ApiException(ErrorCode.ORDER_NOT_FOUND,
                        "Order #" + payload.data().orderId() + " not found"));

        BigDecimal webhookAmount = payload.data().amount();
        if (order.getTotal().compareTo(webhookAmount) != 0) {
            throw new ApiException(ErrorCode.AMOUNT_MISMATCH,
                    "Webhook amount " + webhookAmount + " does not match order total " + order.getTotal());
        }

        // 5. Record event ID atomically (PK constraint guards parallel replays)
        String processingStatus;
        if ("payment.succeeded".equals(payload.type())) {
            order.setPaymentStatus(PaymentStatus.PAID);
            if (order.getDelayReason() == DelayReason.PAYMENT_PENDING) {
                order.setDelayReason(DelayReason.NONE);
            }
            processingStatus = "PROCESSED_PAID";
            orderRepository.save(order);
            orderService.enqueueStatusChangedEvent(order, order.getStatus(), order.getStatus());
        } else if ("payment.failed".equals(payload.type())) {
            order.setPaymentStatus(PaymentStatus.FAILED);
            processingStatus = "PROCESSED_FAILED";
            orderRepository.save(order);
        } else {
            processingStatus = "IGNORED_EVENT_TYPE";
        }

        try {
            paymentEventRepository.saveAndFlush(new PaymentEvent(
                    payload.id(),
                    payload.type(),
                    order.getId(),
                    webhookAmount,
                    verification.timestamp(),
                    HashUtil.sha256Hex(rawBody),
                    processingStatus
            ));
        } catch (DataIntegrityViolationException ex) {
            throw new ApiException(ErrorCode.DUPLICATE_WEBHOOK_EVENT,
                    "Webhook event '" + payload.id() + "' was already processed concurrently");
        }

        return new PaymentDtos.WebhookAckResponse(
                true, payload.id(), order.getId(), order.getPaymentStatus().name());
    }

    /**
     * Convenience helper for the React UI / local demos: signs a real HMAC webhook payload
     * and feeds it through the exact same verification & replay-protection pipeline.
     */
    @Transactional
    public PaymentDtos.WebhookAckResponse simulateSignedPayment(Long orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ApiException(ErrorCode.ORDER_NOT_FOUND, "Order #" + orderId + " not found"));
        String eventId = "evt_mock_" + orderId + "_" + Instant.now().toEpochMilli();
        try {
            PaymentDtos.WebhookPayload payload = new PaymentDtos.WebhookPayload(
                    eventId,
                    "payment.succeeded",
                    new PaymentDtos.WebhookData(order.getId(), order.getTotal())
            );
            byte[] rawBody = objectMapper.writeValueAsBytes(payload);
            long ts = Instant.now().getEpochSecond();
            String sigHeader = HmacVerifier.buildHeader(webhookSecret, ts, rawBody);
            return processWebhook(sigHeader, rawBody);
        } catch (ApiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to build signed mock payment webhook", ex);
        }
    }
}
