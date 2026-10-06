package org.poscompiler.httpclient.service.impl;

import org.poscompiler.httpclient.dto.HttpResponseDTO;
import org.poscompiler.httpclient.service.HttpClientRestApi;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;

/**
 * Implementation of {@link HttpClientRestApi} using the Java 11+ native {@link HttpClient}.
 * <p>Supports GET, binary POST, and multipart file uploads with configurable base URI.</p>
 */
public class JavaNativeHttpClient implements HttpClientRestApi {

    private final HttpClient client;
    private final String baseUri;

    /**
     * Constructs a JavaNativeHttpClient with the given base URI.
     *
     * @param baseUri the base URI prepended to all API request paths
     */
    public JavaNativeHttpClient(String baseUri) {
        this.baseUri = baseUri;
        this.client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .build();
    }

    @Override
    public HttpResponseDTO<String> postFile(String path, String fileName, byte[] fileContent, Map<String, String> headers) {
        try {
            String boundary = "JavaNativeClient-" + UUID.randomUUID().toString();

            byte[] multipartBody = createMultipartBody(boundary, fileName, fileContent);

            HttpRequest.Builder requestBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(baseUri + path))
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(multipartBody));

            if (headers != null) {
                headers.forEach(requestBuilder::header);
            }

            HttpResponse<String> response = client.send(
                    requestBuilder.build(),
                    HttpResponse.BodyHandlers.ofString()
            );

            return new HttpResponseDTO<>(
                    response.statusCode(),
                    response.body(),
                    Map.of()
            );

        } catch (Exception e) {
            throw new RuntimeException("Error HTTP", e);
        }
    }

    /**
     * Posts a file as multipart/form-data using the file's local path.
     *
     * @param path           the API endpoint path (relative to base URI)
     * @param localFilePath  the local file system path to the file
     * @param headers        additional HTTP headers to include
     * @return the HTTP response wrapped in an {@link HttpResponseDTO}
     * @throws RuntimeException if the file cannot be read
     */
    public HttpResponseDTO<String> postFile(String path, String localFilePath, Map<String, String> headers) {
        try {
            Path file = Paths.get(localFilePath);

            String fileName = file.getFileName().toString();

            byte[] fileContent = Files.readAllBytes(file);

            return postFile(path, fileName, fileContent, headers);

        } catch (IOException e) {
            throw new RuntimeException("Error fatal al intentar leer el archivo local: " + localFilePath, e);
        }
    }

    private byte[] createMultipartBody(String boundary, String fileName, byte[] fileContent) {
        String newline = "\r\n";
        StringBuilder head = new StringBuilder();

        head.append("--").append(boundary).append(newline);
        head.append("Content-Disposition: form-data; name=\"file\"; filename=\"").append(fileName).append("\"").append(newline);
        head.append("Content-Type: application/octet-stream").append(newline).append(newline);

        byte[] headBytes = head.toString().getBytes(StandardCharsets.UTF_8);
        byte[] tailBytes = (newline + "--" + boundary + "--" + newline).getBytes(StandardCharsets.UTF_8);

        // Juntamos todo en un solo arreglo de bytes: [Cabecera] + [Archivo] + [Cierre]
        byte[] completeBody = new byte[headBytes.length + fileContent.length + tailBytes.length];
        System.arraycopy(headBytes, 0, completeBody, 0, headBytes.length);
        System.arraycopy(fileContent, 0, completeBody, headBytes.length, fileContent.length);
        System.arraycopy(tailBytes, 0, completeBody, headBytes.length + fileContent.length, tailBytes.length);

        return completeBody;
    }

    @Override
    public <T> HttpResponseDTO<T> get(String path, Class<T> responseType, Map<String, String> headers) {
        try {
            HttpRequest.Builder requestBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(baseUri + path))
                    .GET();

            if (headers != null) {
                headers.forEach(requestBuilder::header);
            }

            java.net.http.HttpResponse<String> response = client.send(
                    requestBuilder.build(),
                    java.net.http.HttpResponse.BodyHandlers.ofString()
            );

            T body = (T) response.body();

            return new HttpResponseDTO<>(response.statusCode(), body, Map.of());
        } catch (Exception e) {
            throw new RuntimeException("Error crítico en la petición GET", e);
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> HttpResponseDTO<T> post(String path, Object body, Class<T> responseType, Map<String, String> headers) {
        try {
            HttpRequest.BodyPublisher publisher;
            if (body instanceof byte[]) {
                publisher = HttpRequest.BodyPublishers.ofByteArray((byte[]) body);
            } else if (body instanceof String) {
                publisher = HttpRequest.BodyPublishers.ofString((String) body);
            } else {
                throw new IllegalArgumentException("Cuerpo no soportado. Usa byte[] o String para envíos binarios.");
            }

            HttpRequest.Builder requestBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(baseUri + path))
                    .POST(publisher);

            if (headers != null) {
                headers.forEach(requestBuilder::header);
            }

            java.net.http.HttpResponse<String> response = client.send(
                    requestBuilder.build(),
                    java.net.http.HttpResponse.BodyHandlers.ofString()
            );

            return new HttpResponseDTO<>(response.statusCode(), (T) response.body(), Map.of());

        } catch (Exception e) {
            throw new RuntimeException(
                    "Error al enviar POST binario a " + baseUri + path + ": " + e.getMessage(), e);
        }
    }
}