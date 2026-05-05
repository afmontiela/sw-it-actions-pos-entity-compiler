package org.poscompiler.service;

public interface CsvConverter {
    public void process(String csvPath, String xsdPath, String outputPath);
    public void processFolder(String folderPath, String xsdPath, String outputPath);
}
