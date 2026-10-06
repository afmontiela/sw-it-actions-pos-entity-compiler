package org.poscompiler.httpclient.dto;

import lombok.*;

import java.util.Map;

/**
 * Generic DTO wrapping an HTTP response with status code, body, and headers.
 *
 * @param <T> the type of the response body
 */
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@ToString
public class HttpResponseDTO<T> {
    private int statusCode;
    private T body;
    private Map<String, String> headers;

    /**
     * Returns whether the HTTP status code indicates a successful response (2xx).
     *
     * @return {@code true} if status is 200-299
     */
    public boolean isSuccess() {
        return statusCode >= 200 && statusCode < 300;
    }
}
