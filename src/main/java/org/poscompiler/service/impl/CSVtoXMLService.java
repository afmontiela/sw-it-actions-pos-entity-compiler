package org.poscompiler.service.impl;

import org.poscompiler.dto.LayoutPOS;
import org.poscompiler.model.UserBatch;
import org.poscompiler.model.UserXML;
import org.poscompiler.service.CsvConverter;
import org.poscompiler.service.CsvReader;
import org.poscompiler.service.UserMapper;
import org.poscompiler.service.XmlMarshaller;

import java.util.List;

public class CSVtoXMLService implements CsvConverter {

    private final CsvReader csvReader;
    private final UserMapper userMapper;
    private final XmlMarshaller xmlMarshaller;

    public CSVtoXMLService(CsvReader csvReader,
                           UserMapper userMapper,
                           XmlMarshaller xmlMarshaller) {
        this.csvReader = csvReader;
        this.userMapper = userMapper;
        this.xmlMarshaller = xmlMarshaller;
    }

    @Override
    public void process(String csvPath, String xsdPath, String outputPath) {
        List<LayoutPOS> records = csvReader.read(csvPath);
        List<UserXML> users = userMapper.map(records);

        UserBatch batch = new UserBatch();
        batch.setUsers(users);

        xmlMarshaller.marshal(batch, xsdPath, outputPath);
    }

    @Override
    public void processFolder(String folderPath, String xsdPath, String outputPath) {
        List<LayoutPOS> records = csvReader.scanFolder(folderPath);
        List<UserXML> users = userMapper.map(records);

        UserBatch batch = new UserBatch();
        batch.setUsers(users);

        xmlMarshaller.marshal(batch, xsdPath, outputPath);
    }
}
