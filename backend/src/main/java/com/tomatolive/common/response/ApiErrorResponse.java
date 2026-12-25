package com.tomatolive.common.response;

import java.time.Instant;
import java.util.List;

public record ApiErrorResponse(
        Instant timestamp,
        int status,
        String error,
        String code,
        String message,
        String path,
        String traceId,
        List<String> details
) {
    public static ApiErrorResponse of(int status, String error, String code, String message,
                                      String path, String traceId, List<String> details) {
        return new ApiErrorResponse(
                Instant.now(),
                status,
                error,
                code,
                message,
                path,
                traceId,
                details == null ? List.of() : details
        );
    }
}
