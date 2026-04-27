package org.poscompiler.service;

public interface CsvConverter {
    public void process(String csvPath, String xsdPath, String outputPath);
}
