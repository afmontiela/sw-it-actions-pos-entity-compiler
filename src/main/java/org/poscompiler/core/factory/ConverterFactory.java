package org.poscompiler.core.factory;

import org.poscompiler.core.service.*;
import org.poscompiler.core.service.impl.OpenCsvReader;
import org.poscompiler.core.service.impl.CSVtoXMLService;
import org.poscompiler.core.service.impl.TXTtoXMLServiceImpl;
import org.poscompiler.exchangerate.binding.ExchangeRateBatch;
import org.poscompiler.exchangerate.dto.ExchangeRateDTO;
import org.poscompiler.exchangerate.mapper.ExchangeRateMapper;
import org.poscompiler.exchangerate.mapper.impl.ExchangeRateBatchMapper;
import org.poscompiler.exchangerate.mapper.impl.LayoutExchangeRateMapper;
import org.poscompiler.store.binding.StoreBatch;
import org.poscompiler.store.dto.LayoutTiendaDTO;
import org.poscompiler.store.service.StoreMapper;
import org.poscompiler.store.service.impl.LayoutStoreMapper;
import org.poscompiler.store.service.impl.StoreBatchMapper;
import org.poscompiler.user.binding.UserBatch;
import org.poscompiler.user.dto.LayoutUserDTO;
import org.poscompiler.user.service.ProfileRoleService;
import org.poscompiler.user.service.UserMapper;
import org.poscompiler.user.service.impl.LayoutPosUserMapper;
import org.poscompiler.user.service.impl.ProfileRoleServiceDictImpl;
import org.poscompiler.user.service.impl.UserBatchMapper;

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
        XmlMarshaller<UserBatch> marshaller = MarshallerFactory.createUserMarshaller();
        ProfileRoleService profileService = new ProfileRoleServiceDictImpl();
        UserMapper userMapper = new LayoutPosUserMapper(profileService);
        BatchMapper<LayoutUserDTO, UserBatch> batchMapper = new UserBatchMapper(userMapper);
        CsvReader<LayoutUserDTO> reader = new OpenCsvReader();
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
        XmlMarshaller<StoreBatch> marshaller = MarshallerFactory.createStoreMarshaller();
        StoreMapper storeMapper = new LayoutStoreMapper();
        BatchMapper<LayoutTiendaDTO, StoreBatch> batchMapper = new StoreBatchMapper(storeMapper);
        TxtReader<LayoutTiendaDTO> reader = ReaderFactory.createLayoutTiendaReader();
        TXTtoXMLService txtConverter = new TXTtoXMLServiceImpl<>(reader, batchMapper, marshaller);

        return txtConverter::process;
    }

    public static EntityConverter createExchangeRateConverter() {
        XmlMarshaller<ExchangeRateBatch> marshaller = MarshallerFactory.createExchangeMarshaller();
        ExchangeRateMapper exchangeRateMapper = new LayoutExchangeRateMapper();
        BatchMapper<ExchangeRateDTO, ExchangeRateBatch> batchMapper = new ExchangeRateBatchMapper(exchangeRateMapper);
        TxtReader<ExchangeRateDTO> reader = ReaderFactory.createLayoutExchangeRateReader();
        TXTtoXMLService txtConverter = new TXTtoXMLServiceImpl<>(reader, batchMapper, marshaller);

        return txtConverter::process;
    }

}