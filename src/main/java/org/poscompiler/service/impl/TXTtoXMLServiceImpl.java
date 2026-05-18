package org.poscompiler.service.impl;

import org.poscompiler.service.BatchMapper;
import org.poscompiler.service.TXTtoXMLService;
import org.poscompiler.service.TxtReader;
import org.poscompiler.service.XmlMarshaller;

import java.util.List;

public class TXTtoXMLServiceImpl<I, O> implements TXTtoXMLService {

    private final TxtReader<I> txtReader;
    private final BatchMapper<I, O> batchMapper;
    private final XmlMarshaller xmlMarshaller;

    public TXTtoXMLServiceImpl(TxtReader<I> txtReader,
                               BatchMapper<I, O> batchMapper,
                               XmlMarshaller xmlMarshaller) {
        this.txtReader = txtReader;
        this.batchMapper = batchMapper;
        this.xmlMarshaller = xmlMarshaller;
    }

    @Override
    public void process(String csvPath, String xsdPath, String outputPath) {
        List<I> records = txtReader.read(csvPath);
        O batch = batchMapper.mapToBatch(records);
        xmlMarshaller.marshal(batch, xsdPath, outputPath);
    }

    @Override
    public void processFolder(String folderPath, String xsdPath, String outputPath) {

    }
}
