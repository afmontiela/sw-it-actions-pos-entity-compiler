package org.poscompiler.core.factory;

import org.poscompiler.core.mapper.AbstractBatchMapper;
import org.poscompiler.core.mapper.BatchMapper;
import org.poscompiler.core.mapper.Mapper;
import org.poscompiler.core.service.*;
import org.poscompiler.core.service.impl.OpenCsvReader;
import org.poscompiler.core.service.impl.CSVtoXMLService;
import org.poscompiler.user.binding.EnactorUserXML;
import org.poscompiler.user.binding.UserBatch;
import org.poscompiler.user.dto.UserCsvDTO;
import org.poscompiler.user.mapper.UserCsvRecordMapper;
import org.poscompiler.user.service.ProfileRoleService;
import org.poscompiler.user.service.impl.UserCsvDtoToEnactorXmlMapper;
import org.poscompiler.user.service.impl.ProfileRoleServiceDictImpl;

import java.io.File;

/**
 * Factory that assembles the complete conversion pipeline for each entity.
 * <p>
 * Builds and returns the appropriate {@link EntityConverter} for each entity
 * type, with all its dependencies: reader, mapper, batch mapper, and marshaller.
 * </p>
 */
public abstract class ConverterFactory {

    /**
     * Creates the full conversion pipeline for user CSV files.
     *
     * @return a configured {@link EntityConverter} for user entities
     */
    public static EntityConverter createUserConverter() {

        ProfileRoleService profileService = new ProfileRoleServiceDictImpl();

        // XML validator marshaller
        XmlMarshaller<UserBatch> marshaller = MarshallerFactory.createUserMarshaller();

        // Build a reader csv file to retrieve users
        CsvReader<UserCsvDTO> reader = new OpenCsvReader<>(UserCsvRecordMapper::fromStringArray);

        // Mapper for convert csv to xml
        Mapper<UserCsvDTO, EnactorUserXML> xmlMapper = new UserCsvDtoToEnactorXmlMapper(profileService);

        // Mapper and wrapper
        BatchMapper<UserCsvDTO, UserBatch> batchMapper = new AbstractBatchMapper<>(
                xmlMapper, UserBatch::new, UserBatch::setUsers);

        CsvConverter csvConverter = new CSVtoXMLService(reader, batchMapper, marshaller);

        return (inputPath, xsdPath, outputPath) -> {
            File f = new File(inputPath);
            if (f.isDirectory()) {
                csvConverter.processFolder(inputPath, xsdPath, outputPath);
            } else {
                csvConverter.process(inputPath, xsdPath, outputPath);
            }
        };
    }

    /**
     * Creates the full conversion pipeline for store TXT/DAT files.
     *
     * @return a configured {@link EntityConverter} for store entities
     */
    public static EntityConverter createStoreConverter() {
//        XmlMarshaller<StoreBatch> marshaller = MarshallerFactory.createStoreMarshaller();
//        StoreMapper storeMapper = new LayoutStoreMapper();
//        BatchMapper<LayoutTiendaDTO, StoreBatch> batchMapper = new StoreBatchMapper(storeMapper);
//        TxtReader<LayoutTiendaDTO> reader = ReaderFactory.createLayoutTiendaReader();
//        TXTtoXMLService txtConverter = new TXTtoXMLServiceImpl<>(reader, batchMapper, marshaller);

        return null;
    }

    public static EntityConverter createExchangeRateConverter() {
        return null;
    }

}