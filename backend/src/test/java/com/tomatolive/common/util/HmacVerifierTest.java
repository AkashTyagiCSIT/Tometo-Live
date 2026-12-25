package com.tomatolive.common.util;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class HmacVerifierTest {

    private static final String SECRET = "whsec_aiopen_r2_test";

    @Test
    void acceptsValidSignature() {
        Instant now = Instant.ofEpochSecond(1700000000L);
        byte[] raw = "{\"id\":\"evt_1\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":1,\"amount\":450}}".getBytes(StandardCharsets.UTF_8);
        String header = HmacVerifier.buildHeader(SECRET, now.getEpochSecond(), raw);

        HmacVerifier.VerificationResult res = HmacVerifier.verify(header, raw, SECRET, 300, now.plusSeconds(10));
        assertTrue(res.valid());
        assertEquals(now.getEpochSecond(), res.timestamp());
    }

    @Test
    void rejectsTamperedBodyAndWrongSecret() {
        Instant now = Instant.ofEpochSecond(1700000000L);
        byte[] raw = "{\"id\":\"evt_1\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":1,\"amount\":450}}".getBytes(StandardCharsets.UTF_8);
        byte[] tampered = "{\"id\":\"evt_1\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":1,\"amount\":1}}".getBytes(StandardCharsets.UTF_8);
        String header = HmacVerifier.buildHeader(SECRET, now.getEpochSecond(), raw);

        assertFalse(HmacVerifier.verify(header, tampered, SECRET, 300, now).valid());
        assertFalse(HmacVerifier.verify(header, raw, "wrong_secret", 300, now).valid());
    }

    @Test
    void rejectsStaleTimestampAndMissingHeader() {
        Instant now = Instant.ofEpochSecond(1700000000L);
        byte[] raw = "{}".getBytes(StandardCharsets.UTF_8);
        String oldHeader = HmacVerifier.buildHeader(SECRET, now.getEpochSecond() - 600, raw);

        assertFalse(HmacVerifier.verify(oldHeader, raw, SECRET, 300, now).valid());
        assertFalse(HmacVerifier.verify(null, raw, SECRET, 300, now).valid());
        assertFalse(HmacVerifier.verify("bad-header", raw, SECRET, 300, now).valid());
    }
}
