package org.poscompiler.core.service;

/**
 * Interface for converting CSV files to XML.
 * <p>
 * Defines operations to process a single file or an entire folder
 * of CSV files, producing an XML output.
 * </p>
 */
public interface CsvConverter {
    /**
     * Processes a single CSV file into XML.
     *
     * @param csvPath    path to the input CSV file
     * @param xsdPath    path to the XSD schema for validation
     * @param outputPath path for the generated XML file
     */
    void process(String csvPath, String xsdPath, String outputPath);

    /**
     * Processes all CSV files in a folder into a single XML.
     *
     * @param folderPath path to the folder containing CSV files
     * @param xsdPath    path to the XSD schema for validation
     * @param outputPath path for the generated XML file
     */
    void processFolder(String folderPath, String xsdPath, String outputPath);
}
