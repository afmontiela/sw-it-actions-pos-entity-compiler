package org.poscompiler.service.impl;

import org.poscompiler.service.BatchMapper;
import org.poscompiler.service.CsvConverter;
import org.poscompiler.service.CsvReader;
import org.poscompiler.service.XmlMarshaller;

import java.util.List;

public class CSVtoXMLService<I, O> implements CsvConverter {

    private final CsvReader<I> csvReader;
    private final BatchMapper<I, O> batchMapper;
    private final XmlMarshaller xmlMarshaller;

    public CSVtoXMLService(CsvReader<I> csvReader,
                           BatchMapper<I, O> batchMapper,
                           XmlMarshaller xmlMarshaller) {
        this.csvReader = csvReader;
        this.batchMapper = batchMapper;
        this.xmlMarshaller = xmlMarshaller;
    }

    @Override
    public void process(String csvPath, String xsdPath, String outputPath) {
        // 1. Lee cualquier DTO (I)
        List<I> records = csvReader.read(csvPath);

        // 2. Transforma cualquier DTO (I) en cualquier Batch (O)
        O batch = batchMapper.mapToBatch(records);
        // 3. Escribe el XML
        xmlMarshaller.marshal(batch, xsdPath, outputPath);
    }

    @Override
    public void processFolder(String folderPath, String xsdPath, String outputPath) {
        List<I> records = csvReader.scanFolder(folderPath);
        O batch = batchMapper.mapToBatch(records);
        xmlMarshaller.marshal(batch, xsdPath, outputPath);
    }
}