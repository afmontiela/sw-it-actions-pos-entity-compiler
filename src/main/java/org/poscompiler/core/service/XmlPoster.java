package org.poscompiler.core.service;

import org.poscompiler.httpclient.dto.HttpResponseDTO;
import org.poscompiler.httpclient.service.HttpClientRestApi;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;

/**
 * HTTP poster that reads a generated XML file from disk and sends it
 * to a configurable Enactor REST API endpoint.
 * <p>Uses an {@link HttpClientRestApi} for binary POST
 * with {@code Content-Type: application/xml} and Bearer token authentication.
 * The API path is constructed by concatenating the base import URL, the file name,
 * and the async parameter.</p>
 */
public class XmlPoster {

    private final HttpClientRestApi httpClient;
    private final String authToken;
    private final String apiImportBaseUrl;
    private final String apiAsyncParam;

    public XmlPoster(HttpClientRestApi httpClient, String authToken,
                     String apiImportBaseUrl, String apiAsyncParam) {
        this.httpClient = httpClient;
        this.authToken = authToken;
        this.apiImportBaseUrl = apiImportBaseUrl;
        this.apiAsyncParam = apiAsyncParam;
    }

    public void post(String xmlOutputPath) {
        Path localPath = Paths.get(xmlOutputPath);
        String fileName = localPath.getFileName().toString();
        String apiPath = apiImportBaseUrl + fileName + apiAsyncParam;
        Map<String, String> headers = Map.of(
                "Content-Type", "application/xml",
                "Authorization", authToken
        );

        try {
            byte[] fileContent = Files.readAllBytes(localPath);

            System.out.println("Enviando " + fileName + " de forma binaria a " + apiPath + "...");

            HttpResponseDTO<String> response = httpClient.post(
                    apiPath,
                    fileContent,
                    String.class,
                    headers
            );

            System.out.println("Codigo de Respuesta HTTP: " + response.getStatusCode());
            System.out.println("Cuerpo de la Respuesta:\n" + response.getBody());

        } catch (IOException e) {
            throw new RuntimeException("Error posting XML file: " + xmlOutputPath, e);
        }
    }
}
