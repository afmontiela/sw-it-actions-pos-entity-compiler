package org.poscompiler.core.service;

/**
 * Interface for converting TXT/DAT files to XML.
 * <p>
 * Processes delimited text files (pipe-separated) and generates
 * XML validated against an XSD schema.
 * </p>
 */
public interface TXTtoXMLService {
    /**
     * Processes a single TXT/DAT file into XML.
     *
     * @param txtPath    path to the input text file
     * @param xsdPath    path to the XSD schema for validation
     * @param outputPath path for the generated XML file
     */
    void process(String txtPath, String xsdPath, String outputPath);

    /**
     * Folder processing is not supported for TXT/DAT files.
     *
     * @throws UnsupportedOperationException always
     */
    void processFolder(String folderPath, String xsdPath, String outputPath);
}
