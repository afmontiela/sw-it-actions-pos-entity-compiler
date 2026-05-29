package org.poscompiler.core.service.impl;

import org.poscompiler.core.service.BatchMapper;
import org.poscompiler.core.service.CsvConverter;
import org.poscompiler.core.service.CsvReader;
import org.poscompiler.core.service.XmlMarshaller;

import java.util.List;

/**
 * Generic orchestrator for CSV → XML conversion.
 * <p>
 * Implements the pipeline pattern: reads CSV records, maps them to a
 * batch object, and serializes to XML with XSD validation.
 * </p>
 *
 * @param <I> the input DTO type (CSV row)
 * @param <O> the output batch type
 */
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
        List<I> records = csvReader.read(csvPath);
        O batch = batchMapper.mapToBatch(records);
        xmlMarshaller.marshal(batch, xsdPath, outputPath);
    }

    @Override
    public void processFolder(String folderPath, String xsdPath, String outputPath) {
        List<I> records = csvReader.scanFolder(folderPath);
        O batch = batchMapper.mapToBatch(records);
        xmlMarshaller.marshal(batch, xsdPath, outputPath);
    }
}