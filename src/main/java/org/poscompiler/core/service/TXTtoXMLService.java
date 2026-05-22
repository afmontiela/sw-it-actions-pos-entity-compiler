package org.poscompiler.core.service;

public interface TXTtoXMLService {
    public void process(String csvPath, String xsdPath, String outputPath);
    public void processFolder(String folderPath, String xsdPath, String outputPath);
}
