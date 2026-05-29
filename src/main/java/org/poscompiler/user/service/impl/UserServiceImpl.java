package org.poscompiler.user.service.impl;

import io.github.cdimascio.dotenv.Dotenv;
import org.poscompiler.core.Constants;
import org.poscompiler.core.service.CsvConverter;
import org.poscompiler.core.util.PathUtils;
import org.poscompiler.httpclient.dto.HttpResponseDTO;
import org.poscompiler.httpclient.service.HttpClientRestApi;
import org.poscompiler.user.service.UserService;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;

/**
 * Implementation of {@link UserService} that processes CSV input, converts to XML using
 * a {@link CsvConverter}, optionally posts the result to a remote API, and returns the output path.
 */
public class UserServiceImpl implements UserService {

    private CsvConverter csvConverter;
    private HttpClientRestApi clientRestApi;

    /**
     * Constructs a UserServiceImpl with the required converters and HTTP client.
     *
     * @param csvConverter      the CSV converter used to process and marshal user data
     * @param httpClientRestApi the HTTP client for optional API posting
     */
    public UserServiceImpl(CsvConverter csvConverter, HttpClientRestApi httpClientRestApi) {
        this.csvConverter = csvConverter;
        this.clientRestApi = httpClientRestApi;
    }

    @Override
    public String buildUsersFromCSVtoXML(String csvPath, String xsdPath, String outputDir, boolean shouldPost) {
        String xmlOutputPath = PathUtils.buildTimestampedPath(outputDir, "users", ".xml");
        File inputFile = new File(csvPath);
        Dotenv dotenv = Dotenv.load();

        if (inputFile.isDirectory()) {
            csvConverter.processFolder(csvPath, xsdPath, xmlOutputPath);
        } else {
            csvConverter.process(csvPath, xsdPath, xmlOutputPath);
        }

        if (shouldPost) {
            Path localPath = Paths.get(xmlOutputPath);
            String fileName = localPath.getFileName().toString();
            String apiPath = Constants.API_ENACTOR_URL_IMPORT + fileName + Constants.API_ENACTOR_URL_ASYNC_FALSE;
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
