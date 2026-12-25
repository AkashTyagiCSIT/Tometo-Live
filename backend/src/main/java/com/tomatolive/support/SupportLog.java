package com.tomatolive.support;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "support_logs")
public class SupportLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_id", nullable = false)
    private Long orderId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String question;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String answer;

    @Column(name = "actual_status", nullable = false, length = 24)
    private String actualStatus;

    @Column(name = "delay_reason", nullable = false, length = 32)
    private String delayReason;

    @Column(name = "tool_calls", nullable = false, columnDefinition = "TEXT")
    private String toolCalls;

    @Column(nullable = false, length = 40)
    private String mode;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    public SupportLog() {}

    public SupportLog(Long orderId, Long userId, String question, String answer,
                      String actualStatus, String delayReason, String toolCalls, String mode) {
        this.orderId = orderId;
        this.userId = userId;
        this.question = question;
        this.answer = answer;
        this.actualStatus = actualStatus;
        this.delayReason = delayReason;
        this.toolCalls = toolCalls;
        this.mode = mode;
        this.createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public Long getOrderId() { return orderId; }
    public String getQuestion() { return question; }
    public String getAnswer() { return answer; }
    public String getActualStatus() { return actualStatus; }
    public String getDelayReason() { return delayReason; }
    public String getToolCalls() { return toolCalls; }
    public String getMode() { return mode; }
    public Instant getCreatedAt() { return createdAt; }
}
