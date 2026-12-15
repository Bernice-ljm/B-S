package edu.zju.approval.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.Map;

public record ApiError(String code, String message, String path, Instant timestamp,
                       @JsonInclude(JsonInclude.Include.NON_EMPTY) Map<String, Object> details) {
    public ApiError(String code, String message, String path, Instant timestamp) {
        this(code, message, path, timestamp, Map.of());
    }
}
