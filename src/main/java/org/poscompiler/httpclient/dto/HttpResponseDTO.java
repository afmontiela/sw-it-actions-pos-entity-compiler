package org.poscompiler.httpclient.dto;

import lombok.*;

import java.util.Map;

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

    public boolean isSuccess() {
        return statusCode >= 200 && statusCode < 300;
    }
}
