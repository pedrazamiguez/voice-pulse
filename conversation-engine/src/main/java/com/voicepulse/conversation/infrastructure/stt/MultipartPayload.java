package com.voicepulse.conversation.infrastructure.stt;

import java.util.Arrays;
import java.util.Objects;

/**
 * Immutable value record carrying an RFC 7578 {@code multipart/form-data} content-type header and
 * serialized request body bytes.
 */
public record MultipartPayload(String contentType, byte[] body) {

    public MultipartPayload {
        if (contentType == null || contentType.isBlank()) {
            throw new IllegalArgumentException("contentType must not be null or blank");
        }
        Objects.requireNonNull(body, "body cannot be null");
        if (body.length == 0) {
            throw new IllegalArgumentException("body must be non-empty");
        }
        body = body.clone();
    }

    @Override
    public byte[] body() {
        return body.clone();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof MultipartPayload that)) {
            return false;
        }
        return Objects.equals(contentType, that.contentType) && Arrays.equals(body, that.body);
    }

    @Override
    public int hashCode() {
        int result = Objects.hash(contentType);
        result = 31 * result + Arrays.hashCode(body);
        return result;
    }

    @Override
    public String toString() {
        return "MultipartPayload[contentType=" + contentType + ", bodyBytes=" + body.length + "]";
    }
}
