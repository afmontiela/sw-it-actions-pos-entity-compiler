package org.poscompiler.httpclient.service;

import java.util.Map;

public interface HttpClientRestApi {

    HttpResponse<String> postFile(String path, String fileName, byte[] fileContent, Map<String, String> headers);

    <T> HttpResponse<T> post(String path, Object body, Class<T> responseType, Map<String, String> headers);

    <T> HttpResponse<T> get(String path, Class<T> responseType, Map<String, String> headers);

    // --- Clase anidada o interfaz interna para encapsular la respuesta HTTP ---
    class HttpResponse<T> {
        private final int statusCode;
        private final T body;
        private final Map<String, String> headers;

        public HttpResponse(int statusCode, T body, Map<String, String> headers) {
            this.statusCode = statusCode;
            this.body = body;
            this.headers = headers;
        }

        public int getStatusCode() { return statusCode; }
        public T getBody() { return body; }
        public Map<String, String> getHeaders() { return headers; }

        public boolean isSuccess() {
            return statusCode >= 200 && statusCode < 300;
        }
    }
}