package org.poscompiler.httpclient.service;

import org.poscompiler.httpclient.dto.HttpResponseDTO;

import java.util.Map;

/**
 * Interface defining the HTTP client operations available for REST API communication.
 * <p>Supports GET, binary POST, and multipart file upload operations.</p>
 */
public interface HttpClientRestApi {

    /**
     * Posts a file as a multipart/form-data upload.
     *
     * @param path        the API endpoint path (relative to base URI)
     * @param fileName    the file name to include in the multipart body
     * @param fileContent the raw byte content of the file
     * @param headers     additional HTTP headers to include
     * @return the HTTP response wrapped in an {@link HttpResponseDTO}
     */
    HttpResponseDTO<String> postFile(String path, String fileName, byte[] fileContent, Map<String, String> headers);

    /**
     * Performs a POST request with a raw body (byte[] or String).
     *
     * @param path         the API endpoint path (relative to base URI)
     * @param body         the request body, either a {@code byte[]} or {@code String}
     * @param responseType the expected response type class
     * @param headers      additional HTTP headers to include
     * @param <T>          the response body type
     * @return the HTTP response wrapped in an {@link HttpResponseDTO}
     */
    <T> HttpResponseDTO<T> post(String path, Object body, Class<T> responseType, Map<String, String> headers);

    /**
     * Performs a GET request.
     *
     * @param path         the API endpoint path (relative to base URI)
     * @param responseType the expected response type class
     * @param headers      additional HTTP headers to include
     * @param <T>          the response body type
     * @return the HTTP response wrapped in an {@link HttpResponseDTO}
     */
    <T> HttpResponseDTO<T> get(String path, Class<T> responseType, Map<String, String> headers);
}