package com.tomatolive.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.auth.UserPrincipal;
import com.tomatolive.common.exception.ApiException;
import com.tomatolive.common.exception.ErrorCode;
import com.tomatolive.dispatch.DispatchOffer;
import com.tomatolive.dispatch.DispatchOfferRepository;
import com.tomatolive.location.LocationDtos;
import com.tomatolive.location.RiderGeoRepository;
import com.tomatolive.order.DelayReason;
import com.tomatolive.order.Order;
import com.tomatolive.order.OrderRepository;
import com.tomatolive.order.OrderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.*;

/**
 * M7 AI Support Service:
 *  - Executes live read-only backend tool calls BEFORE calling the LLM.
 *  - Feeds strictly grounded DB/Redis tool outputs into Gemini or OpenAI-compatible API.
 *  - Injects actualStatus & delayReason directly from backend truth (zero hallucinated statuses).
 *  - Cleanly falls back to deterministic tool-grounded text if LLM_API_KEY is unset or unavailable.
 */
@Service
public class SupportAiService {

    private static final Logger log = LoggerFactory.getLogger(SupportAiService.class);

    private final OrderRepository orderRepository;
    private final OrderService orderService;
    private final DispatchOfferRepository offerRepository;
    private final RiderGeoRepository geoRepository;
    private final SupportTools tools;
    private final DelayClassifier delayClassifier;
    private final SupportLogRepository logRepository;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    private final String llmProvider;
    private final String llmApiKey;
    private final String llmModel;
    private final String openaiBaseUrl;

    public SupportAiService(OrderRepository orderRepository,
                            OrderService orderService,
                            DispatchOfferRepository offerRepository,
                            RiderGeoRepository geoRepository,
                            SupportTools tools,
                            DelayClassifier delayClassifier,
                            SupportLogRepository logRepository,
                            ObjectMapper objectMapper,
                            RestClient.Builder restClientBuilder,
                            @Value("${tomato.llm.provider:gemini}") String llmProvider,
                            @Value("${tomato.llm.api-key:}") String llmApiKey,
                            @Value("${tomato.llm.model:gemini-2.5-flash}") String llmModel,
                            @Value("${tomato.llm.openai-base-url:https://api.openai.com/v1}") String openaiBaseUrl) {
        this.orderRepository = orderRepository;
        this.orderService = orderService;
        this.offerRepository = offerRepository;
        this.geoRepository = geoRepository;
        this.tools = tools;
        this.delayClassifier = delayClassifier;
        this.logRepository = logRepository;
        this.objectMapper = objectMapper;
        this.restClient = restClientBuilder.build();
        this.llmProvider = llmProvider;
        this.llmApiKey = llmApiKey;
        this.llmModel = llmModel;
        this.openaiBaseUrl = openaiBaseUrl;
    }

    @Transactional
    public SupportDtos.AskResponse ask(SupportDtos.AskRequest req, UserPrincipal principal) {
        Order order = orderRepository.findDetailedById(req.orderId())
                .orElseThrow(() -> new ApiException(ErrorCode.ORDER_NOT_FOUND, "Order #" + req.orderId() + " not found"));
        // Enforce ownership BEFORE executing any tools or calling the LLM
        orderService.enforceReadOwnership(order, principal);

        Instant now = Instant.now();
        List<String> toolCalls = new ArrayList<>();
        Map<String, Object> snapshot = new LinkedHashMap<>();

        snapshot.put("orderDetails", tools.getOrderDetails(order));
        toolCalls.add("getOrderDetails(" + order.getId() + ")");

        snapshot.put("paymentStatus", tools.getPaymentStatus(order));
        toolCalls.add("getPaymentStatus(" + order.getId() + ")");

        snapshot.put("dispatchInfo", tools.getActiveDispatchInfo(order, now));
        toolCalls.add("getActiveDispatchInfo(" + order.getId() + ")");

        snapshot.put("liveTracking", tools.getLiveTrackingInfo(order));
        toolCalls.add("getLiveTrackingInfo(" + order.getId() + ")");

        snapshot.put("timeline", tools.getOrderTimeline(order.getId()));
        toolCalls.add("getOrderTimeline(" + order.getId() + ")");

        List<DispatchOffer> offers = offerRepository.findByOrderIdOrderByAttemptNumberAscOfferedAtAsc(order.getId());
        Optional<LocationDtos.RiderLocationState> riderLoc = order.getAssignedRider() != null
                ? geoRepository.getState(order.getAssignedRider().getId()) : Optional.empty();
        long nearbyOnline = ((Number) ((Map<?, ?>) snapshot.get("dispatchInfo"))
                .get("nearbyOnlineRidersWithin8km")).longValue();

        DelayReason delayReason = delayClassifier.classify(order, offers, riderLoc, nearbyOnline, now);
        if (order.getDelayReason() != delayReason) {
            order.setDelayReason(delayReason);
            orderRepository.save(order);
        }

        String mode = "deterministic-fallback";
        String answer;
        if (llmApiKey != null && !llmApiKey.isBlank()) {
            Optional<String> llmAnswer = callLlmGrounded(req.question(), snapshot, delayReason);
            if (llmAnswer.isPresent()) {
                answer = llmAnswer.get();
                mode = "llm-grounded:" + llmProvider;
            } else {
                answer = buildDeterministicAnswer(order, snapshot, delayReason);
            }
        } else {
            answer = buildDeterministicAnswer(order, snapshot, delayReason);
        }

        logRepository.save(new SupportLog(
                order.getId(),
                principal.userId(),
                req.question(),
                answer,
                order.getStatus().name(),
                delayReason.name(),
                toJson(toolCalls),
                mode
        ));

        return new SupportDtos.AskResponse(
                order.getId(),
                order.getStatus(),
                delayReason,
                answer,
                toolCalls,
                snapshot,
                mode,
                now
        );
    }

    private Optional<String> callLlmGrounded(String question, Map<String, Object> snapshot, DelayReason delayReason) {
        String systemPrompt = """
                You are Tomato Live's order support assistant.
                CRITICAL RULES:
                1. Answer strictly using the verified backend TOOL_DATA JSON provided below.
                2. NEVER invent, guess, or alter an order status, ETA, or rider location.
                3. If a field is null or missing, explicitly state it is not yet available.
                4. Mention the classified delay reason if it is not NONE.
                5. Keep responses concise (2–3 sentences), empathetic, and factual.
                """;
        String userPrompt = "CLASSIFIED_DELAY_REASON: " + delayReason.name()
                + "\nTOOL_DATA: " + toJson(snapshot)
                + "\nCUSTOMER_QUESTION: " + question;

        try {
            if ("openai".equalsIgnoreCase(llmProvider)) {
                Map<String, Object> body = Map.of(
                        "model", llmModel,
                        "temperature", 0.1,
                        "messages", List.of(
                                Map.of("role", "system", "content", systemPrompt),
                                Map.of("role", "user", "content", userPrompt)
                        )
                );
                String resp = restClient.post()
                        .uri(openaiBaseUrl + "/chat/completions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Authorization", "Bearer " + llmApiKey)
                        .body(body)
                        .retrieve()
                        .body(String.class);
                JsonNode root = objectMapper.readTree(resp);
                String text = root.path("choices").path(0).path("message").path("content").asText();
                return text.isBlank() ? Optional.empty() : Optional.of(text.trim());
            } else {
                String uri = "https://generativelanguage.googleapis.com/v1beta/models/"
                        + llmModel + ":generateContent?key=" + llmApiKey;
                Map<String, Object> body = Map.of(
                        "systemInstruction", Map.of("parts", List.of(Map.of("text", systemPrompt))),
                        "contents", List.of(Map.of("role", "user", "parts", List.of(Map.of("text", userPrompt)))),
                        "generationConfig", Map.of("temperature", 0.1, "maxOutputTokens", 220)
                );
                String resp = restClient.post()
                        .uri(uri)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(body)
                        .retrieve()
                        .body(String.class);
                JsonNode root = objectMapper.readTree(resp);
                String text = root.path("candidates").path(0).path("content").path("parts").path(0).path("text").asText();
                return text.isBlank() ? Optional.empty() : Optional.of(text.trim());
            }
        } catch (Exception ex) {
            log.warn("LLM support call failed ({}); using deterministic grounded fallback: {}", llmProvider, ex.getMessage());
            return Optional.empty();
        }
    }

    @SuppressWarnings("unchecked")
    private String buildDeterministicAnswer(Order order, Map<String, Object> snapshot, DelayReason delayReason) {
        Map<String, Object> dispatch = (Map<String, Object>) snapshot.get("dispatchInfo");
        Map<String, Object> tracking = (Map<String, Object>) snapshot.get("liveTracking");
        long expired = ((Number) dispatch.get("expiredOffers")).longValue();
        long pending = ((Number) dispatch.get("activePendingOffers")).longValue();
        long nearby = ((Number) dispatch.get("nearbyOnlineRidersWithin8km")).longValue();

        String statusPart = switch (order.getStatus()) {
            case PLACED -> "Order #" + order.getId() + " is currently PLACED at " + order.getRestaurant().getName()
                    + " (payment status: " + order.getPaymentStatus() + ").";
            case ACCEPTED -> "Order #" + order.getId() + " is ACCEPTED and being prepared by "
                    + order.getRestaurant().getName() + ".";
            case READY -> order.getAssignedRider() == null
                    ? "Order #" + order.getId() + " is READY for pickup. Dispatch has sent "
                      + dispatch.get("totalOffersSent") + " offer(s) (" + pending + " active, " + expired
                      + " expired) with " + nearby + " online rider(s) within 8 km."
                    : "Order #" + order.getId() + " is READY and assigned to rider #"
                      + order.getAssignedRider().getId() + ", who is heading to pick it up.";
            case PICKED_UP -> "Order #" + order.getId() + " has been PICKED_UP by rider #"
                    + (order.getAssignedRider() != null ? order.getAssignedRider().getId() : "N/A")
                    + (order.getEtaMinutes() != null ? " with an estimated arrival in " + order.getEtaMinutes() + " minute(s)." : ".");
            case DELIVERED -> "Order #" + order.getId() + " has been DELIVERED.";
            case CANCELLED -> "Order #" + order.getId() + " was CANCELLED.";
        };

        String delayPart = switch (delayReason) {
            case PAYMENT_PENDING -> " It cannot be accepted by the restaurant until payment confirmation arrives.";
            case RESTAURANT_DELAY -> " Ops delay classification: RESTAURANT_DELAY (order preparation is taking longer than expected).";
            case OFFER_EXPIRED_CHURN -> " Ops delay classification: OFFER_EXPIRED_CHURN (prior rider offers timed out after 30s; searching next rider).";
            case RIDER_UNAVAILABLE -> " Ops delay classification: RIDER_UNAVAILABLE (no free rider is currently available in range).";
            case RIDER_OFFLINE -> " Ops delay classification: RIDER_OFFLINE (assigned rider has not sent a GPS ping in over 60 seconds).";
            case RIDER_DELAY -> " Ops delay classification: RIDER_DELAY (delivery transit is taking longer than usual).";
            case CANCELLED, NONE, UNKNOWN -> "";
        };

        if (Boolean.TRUE.equals(tracking.get("riderAssigned")) && tracking.containsKey("lastPingSecondsAgo")) {
            return statusPart + delayPart + " Last rider GPS ping was " + tracking.get("lastPingSecondsAgo") + "s ago.";
        }
        return statusPart + delayPart;
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return "{}";
        }
    }
}
