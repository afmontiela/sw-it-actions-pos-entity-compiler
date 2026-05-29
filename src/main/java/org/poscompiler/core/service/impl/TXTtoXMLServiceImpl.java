package org.poscompiler.core.service.impl;

import org.poscompiler.core.service.BatchMapper;
import org.poscompiler.core.service.TXTtoXMLService;
import org.poscompiler.core.service.TxtReader;
import org.poscompiler.core.service.XmlMarshaller;

import java.util.List;

/**
 * Generic orchestrator for TXT/DAT → XML conversion.
 * <p>
 * Analogous to {@link CSVtoXMLService} but uses {@link TxtReader}
 * as the data source instead of {@link CsvReader}.
 * </p>
 *
 * @param <I> the input DTO type (TXT file line)
 * @param <O> the output batch type
 */
public class TXTtoXMLServiceImpl<I, O> implements TXTtoXMLService {

    private final TxtReader<I> txtReader;
    private final BatchMapper<I, O> batchMapper;
    private final XmlMarshaller<O> xmlMarshaller;

    public TXTtoXMLServiceImpl(TxtReader<I> txtReader,
                               BatchMapper<I, O> batchMapper,
                               XmlMarshaller<O> xmlMarshaller) {
        this.txtReader = txtReader;
        this.batchMapper = batchMapper;
        this.xmlMarshaller = xmlMarshaller;
    }

    @Override
    public void process(String txtPath, String xsdPath, String outputPath) {
        List<I> records = txtReader.read(txtPath);
        O batch = batchMapper.mapToBatch(records);
        xmlMarshaller.marshal(batch, xsdPath, outputPath);
    }

    @Override
    public void processFolder(String folderPath, String xsdPath, String outputPath) {
        throw new UnsupportedOperationException("Folder processing not supported for TXT/DAT files");
    }
}
