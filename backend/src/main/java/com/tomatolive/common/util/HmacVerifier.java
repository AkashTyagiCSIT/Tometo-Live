package com.tomatolive.common.util;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;

/**
 * Verifies Tomato Live / Stripe-style webhook signatures:
 *   X-Signature: t=<unix seconds>,v1=<hex HMAC-SHA256(secret, "<t>.<raw body>")>
 */
public final class HmacVerifier {

    private static final String HMAC_SHA256 = "HmacSHA256";

    private HmacVerifier() {}

    public record VerificationResult(boolean valid, long timestamp, String reason) {
        public static VerificationResult ok(long timestamp) {
            return new VerificationResult(true, timestamp, null);
        }

        public static VerificationResult fail(String reason) {
            return new VerificationResult(false, 0L, reason);
        }
    }

    public static VerificationResult verify(String signatureHeader,
                                            byte[] rawBody,
                                            String secret,
                                            long toleranceSeconds,
                                            Instant now) {
        if (signatureHeader == null || signatureHeader.isBlank()) {
            return VerificationResult.fail("Missing X-Signature header");
        }
        if (secret == null || secret.isBlank()) {
            return VerificationResult.fail("Webhook secret is not configured");
        }

        String tsPart = null;
        String sigPart = null;
        for (String token : signatureHeader.split(",")) {
            String trimmed = token.trim();
            int eq = trimmed.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = trimmed.substring(0, eq).trim();
            String val = trimmed.substring(eq + 1).trim();
            if ("t".equals(key)) {
                tsPart = val;
            } else if ("v1".equals(key)) {
                sigPart = val;
            }
        }

        if (tsPart == null || sigPart == null || sigPart.isEmpty()) {
            return VerificationResult.fail("Malformed X-Signature header; expected t=<unix>,v1=<hex>");
        }

        final long timestamp;
        try {
            timestamp = Long.parseLong(tsPart);
        } catch (NumberFormatException ex) {
            return VerificationResult.fail("Invalid signature timestamp");
        }

        long skew = Math.abs(now.getEpochSecond() - timestamp);
        if (toleranceSeconds > 0 && skew > toleranceSeconds) {
            return VerificationResult.fail("Signature timestamp outside allowed tolerance window");
        }

        String expectedHex = computeSignatureHex(secret, timestamp, rawBody);
        byte[] expectedBytes = expectedHex.getBytes(StandardCharsets.UTF_8);
        byte[] actualBytes = sigPart.toLowerCase().getBytes(StandardCharsets.UTF_8);

        if (!MessageDigest.isEqual(expectedBytes, actualBytes)) {
            return VerificationResult.fail("HMAC signature mismatch");
        }

        return VerificationResult.ok(timestamp);
    }

    public static String computeSignatureHex(String secret, long timestamp, byte[] rawBody) {
        try {
            Mac mac = Mac.getInstance(HMAC_SHA256);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_SHA256));

            ByteArrayOutputStream payload = new ByteArrayOutputStream();
            payload.write((timestamp + ".").getBytes(StandardCharsets.UTF_8));
            if (rawBody != null && rawBody.length > 0) {
                payload.write(rawBody);
            }
            byte[] digest = mac.doFinal(payload.toByteArray());
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to compute HMAC-SHA256 signature", e);
        }
    }

    public static String buildHeader(String secret, long timestamp, byte[] rawBody) {
        return "t=" + timestamp + ",v1=" + computeSignatureHex(secret, timestamp, rawBody);
    }
}
