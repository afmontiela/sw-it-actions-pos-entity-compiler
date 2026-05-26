package org.poscompiler.httpclient.factory;

import org.poscompiler.httpclient.service.HttpClientRestApi;
import org.poscompiler.httpclient.service.impl.JavaNativeHttpClient;

public class ClientFactory {

    private static final String DEFAULT_BASE_URL = "https://jsonplaceholder.typicode.com";

    /**
     * Crea un cliente HTTP apuntando a la URL por defecto.
     */
    public static HttpClientRestApi createClient() {
        return new JavaNativeHttpClient(DEFAULT_BASE_URL);
    }

    /**
     * Crea un cliente HTTP apuntando a un servidor específico (entorno dinámico).
     */
    public static HttpClientRestApi createClient(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("La URL base no puede estar vacía.");
        }
        return new JavaNativeHttpClient(baseUrl);
    }
}