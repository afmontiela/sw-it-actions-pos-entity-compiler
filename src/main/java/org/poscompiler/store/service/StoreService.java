package org.poscompiler.store.service;

/**
 * Service interface for converting store TXT/DAT data to XML format.
 * <p>Coordinates reading, mapping, marshalling, and optional HTTP posting of store data.</p>
 */
public interface StoreService {

    /**
     * Reads store data from a TXT file, converts it to XML, and optionally posts it to an API.
     *
     * @param csvPath    path to the input TXT file
     * @param xsdPath    path to the XSD schema for validation
     * @param outputDir  directory where the generated XML will be written
     * @param shouldPost if {@code true}, posts the generated XML to the configured API endpoint
     * @return the file system path to the generated XML file
     */
    String buildStoresFromTxtToXML(String csvPath, String xsdPath, String outputDir, boolean shouldPost);
}
