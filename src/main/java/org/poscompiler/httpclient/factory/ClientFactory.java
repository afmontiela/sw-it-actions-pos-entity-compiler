package org.poscompiler.httpclient.factory;

import org.poscompiler.httpclient.service.HttpClientRestApi;
import org.poscompiler.httpclient.service.impl.JavaNativeHttpClient;

/**
 * Factory for creating {@link HttpClientRestApi} instances.
 * <p>Provides convenience methods for default and custom-base-URL clients.</p>
 */
public class ClientFactory {

    private static final String DEFAULT_BASE_URL = "https://jsonplaceholder.typicode.com";

    /**
     * Crea un cliente HTTP apuntando a la URL por defecto.
     */
    /**
     * Creates an HTTP client with the default base URL.
     *
     * @return a new {@link HttpClientRestApi} instance
     */
    public static HttpClientRestApi createClient() {
        return new JavaNativeHttpClient(DEFAULT_BASE_URL);
    }

    /**
     * Crea un cliente HTTP apuntando a un servidor específico (entorno dinámico).
     */
    /**
     * Creates an HTTP client pointing to a specific base URL.
     *
     * @param baseUrl the base URL for all API requests (must not be blank)
     * @return a new {@link HttpClientRestApi} instance
     * @throws IllegalArgumentException if baseUrl is null or blank
     */
    public static HttpClientRestApi createClient(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("La URL base no puede estar vacía.");
        }
        return new JavaNativeHttpClient(baseUrl);
    }
}