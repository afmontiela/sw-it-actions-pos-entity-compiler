package org.poscompiler.core.factory;

import org.poscompiler.core.service.*;
import org.poscompiler.core.service.impl.OpenCsvReader;
import org.poscompiler.core.service.impl.CSVtoXMLService;
import org.poscompiler.core.service.impl.TXTtoXMLServiceImpl;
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

/**
 * Factory that assembles the complete conversion pipeline for each entity.
 * <p>
 * Builds and returns the appropriate orchestrator ({@link CsvConverter}
 * for users, {@link TXTtoXMLService} for stores) with all its
 * dependencies: reader, mapper, batch mapper, and marshaller.
 * </p>
 */
public abstract class ConverterFactory {

    /**
     * Creates the full conversion pipeline for user CSV files.
     *
     * @return a configured {@link CsvConverter} for user entities
     */
    public static CsvConverter createUserConverter() {
        XmlMarshaller<UserBatch> marshaller = MarshallerFactory.createUserMarshaller();
        ProfileRoleService profileService = new ProfileRoleServiceDictImpl();
        UserMapper userMapper = new LayoutPosUserMapper(profileService);
        BatchMapper<LayoutUserDTO, UserBatch> batchMapper = new UserBatchMapper(userMapper);
        CsvReader<LayoutUserDTO> reader = new OpenCsvReader();
        return new CSVtoXMLService(reader, batchMapper, marshaller);
    }

    /**
     * Creates the full conversion pipeline for store TXT/DAT files.
     *
     * @return a configured {@link TXTtoXMLService} for store entities
     */
    public static TXTtoXMLService createStoreConverter() {
        XmlMarshaller<StoreBatch> marshaller = MarshallerFactory.createStoreMarshaller();
        StoreMapper storeMapper = new LayoutStoreMapper();
        BatchMapper<LayoutTiendaDTO, StoreBatch> batchMapper = new StoreBatchMapper(storeMapper);
        TxtReader<LayoutTiendaDTO> reader = ReaderFactory.createLayoutTiendaReader();
        return new TXTtoXMLServiceImpl<>(reader, batchMapper, marshaller);
    }

}