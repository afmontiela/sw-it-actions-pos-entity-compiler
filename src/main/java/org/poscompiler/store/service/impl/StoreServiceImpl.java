package org.poscompiler.store.service.impl;

import io.github.cdimascio.dotenv.Dotenv;
import org.poscompiler.core.service.TXTtoXMLService;
import org.poscompiler.core.util.PathUtils;
import org.poscompiler.httpclient.dto.HttpResponseDTO;
import org.poscompiler.httpclient.service.HttpClientRestApi;
import org.poscompiler.store.service.StoreService;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;

/**
 * Implementation of {@link StoreService} that processes TXT/DAT input, converts to XML using
 * a {@link TXTtoXMLService}, optionally posts the result to a remote API, and returns the output path.
 */
public class StoreServiceImpl implements StoreService {

    private TXTtoXMLService txTtoXMLService;
    private HttpClientRestApi clientRestApi;

    /**
     * Constructs a StoreServiceImpl with the required TXT-to-XML service and HTTP client.
     *
     * @param txTtoXMLService the TXT-to-XML conversion orchestrator
     * @param clientRestApi   the HTTP client for optional API posting
     */
    public StoreServiceImpl(TXTtoXMLService txTtoXMLService, HttpClientRestApi clientRestApi) {
        this.txTtoXMLService = txTtoXMLService;
        this.clientRestApi = clientRestApi;
    }

    @Override
    public String buildStoresFromTxtToXML(String csvPath, String xsdPath, String outputDir, boolean shouldPost) {
        String xmlOutputPath = PathUtils.buildTimestampedPath(outputDir, "stores", ".xml");
        File inputFile = new File(csvPath);
        Dotenv dotenv = Dotenv.load();

        txTtoXMLService.process(csvPath, xsdPath, xmlOutputPath);

        if (shouldPost) {
            Path localPath = Paths.get(xmlOutputPath);
            String fileName = localPath.getFileName().toString();
            String apiPath = "/configuration/import/" + fileName + "?async=false";
            Map<String, String> headers = Map.of(
                    "Content-Type", "application/xml",
                    "Authorization", dotenv.get("API_AUTH")
            );

            try {
                byte[] fileContent = Files.readAllBytes(localPath);

                System.out.println("Enviando " + fileName + " de forma binaria a " + apiPath + "...");

                HttpResponseDTO<String> response = clientRestApi.post(
                        apiPath,
                        fileContent,
                        String.class,
                        headers
                );

                System.out.println("Código de Respuesta HTTP: " + response.getStatusCode());
                System.out.println("Cuerpo de la Respuesta:\n" + response.getBody());

            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }

        return xmlOutputPath;
    }
}
