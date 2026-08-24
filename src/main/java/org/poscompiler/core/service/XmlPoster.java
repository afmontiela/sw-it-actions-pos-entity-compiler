package org.poscompiler.core.service;

import org.poscompiler.core.exception.XmlPostException;
import org.poscompiler.httpclient.dto.HttpResponseDTO;
import org.poscompiler.httpclient.service.HttpClientRestApi;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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
 * and the async parameter. Connection failures and non-2xx responses are reported
 * as {@link XmlPostException} with the target URL, status code, and response body.</p>
 */
public class XmlPoster {

    private static final Logger log = LoggerFactory.getLogger(XmlPoster.class);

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

        byte[] fileContent;
        try {
            fileContent = Files.readAllBytes(localPath);
        } catch (IOException e) {
            String reason = rootCauseDescription(e);
            throw new XmlPostException("No se pudo leer el archivo XML generado en '" + xmlOutputPath
                    + "'. Causa: " + reason, apiPath, e);
        }

        System.out.println("Enviando " + fileName + " de forma binaria a " + apiPath + "...");

        HttpResponseDTO<String> response;
        try {
            response = httpClient.post(apiPath, fileContent, String.class, headers);
        } catch (RuntimeException e) {
            String reason = rootCauseDescription(e);
            String detail = e.getMessage() != null && !e.getMessage().isBlank()
                    ? " Detalle: " + e.getMessage()
                    : "";
            log.error("Falló el POST binario a Enactor en {}", apiPath, e);
            throw new XmlPostException("Falló la petición POST a Enactor. URL: " + apiPath
                    + ". Causa: " + reason + "." + detail, apiPath, e);
        }

        if (!response.isSuccess()) {
            String responseBody = response.getBody() == null || response.getBody().isBlank()
                    ? "<sin cuerpo de respuesta>"
                    : response.getBody();
            log.error("Enactor rechazó el archivo {} con status HTTP {}: {}",
                    fileName, response.getStatusCode(), responseBody);
            throw new XmlPostException("Enactor rechazó el archivo " + fileName
                            + ". URL: " + apiPath
                            + ". HTTP " + response.getStatusCode()
                            + ". Respuesta API: " + responseBody,
                    apiPath, response.getStatusCode(), responseBody);
        }

        System.out.println("Codigo de Respuesta HTTP: " + response.getStatusCode());
        System.out.println("Cuerpo de la Respuesta:\n" + response.getBody());
    }

    private String rootCauseDescription(Throwable throwable) {
        Throwable cause = throwable;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        String msg = cause.getMessage();
        return cause.getClass().getSimpleName() + (msg != null && !msg.isBlank() ? ": " + msg : "");
    }
}
