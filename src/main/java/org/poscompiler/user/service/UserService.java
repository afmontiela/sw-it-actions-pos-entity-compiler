package org.poscompiler.user.service;

/**
 * Service interface for converting user CSV data to XML format.
 * <p>Coordinates reading, mapping, marshalling, and optional HTTP posting of user data.</p>
 */
public interface UserService {

    /**
     * Reads user data from a CSV file, converts it to XML, and optionally posts it to an API.
     *
     * @param csvPath    path to the input CSV file or directory
     * @param xsdPath    path to the XSD schema for validation
     * @param outputDir  directory where the generated XML will be written
     * @param shouldPost if {@code true}, posts the generated XML to the configured API endpoint
     * @return the file system path to the generated XML file
     */
    String buildUsersFromCSVtoXML(String csvPath, String xsdPath, String outputDir, boolean shouldPost);
}
