package org.poscompiler.core.config;

import org.poscompiler.core.factory.MarshallerFactory;
import org.poscompiler.core.factory.ReaderFactory;
import org.poscompiler.core.mapper.AbstractBatchMapper;
import org.poscompiler.core.mapper.BatchMapper;
import org.poscompiler.core.mapper.Mapper;
import org.poscompiler.core.service.EntityService;
import org.poscompiler.core.service.TXTtoXMLService;
import org.poscompiler.core.service.TxtReader;
import org.poscompiler.core.service.XmlMarshaller;
import org.poscompiler.core.service.XmlPoster;
import org.poscompiler.core.service.impl.EntityServiceImpl;
import org.poscompiler.core.service.impl.TXTtoXMLServiceImpl;
import org.poscompiler.store.binding.EnactorStoreXML;
import org.poscompiler.store.binding.StoreBatch;
import org.poscompiler.store.dto.StoreDatDTO;
import org.poscompiler.store.mapper.StoreDatRecordMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring wiring for the store (TXT/DAT) conversion pipeline.
 * <p>
 * Replaces {@code ConverterFactory#createStoreConverter()}. The {@link EntityService}
 * bean is named {@code store} so that Spring injects it into the
 * {@code Map<String, EntityService>} keyed by entity flag.
 * </p>
 */
@Configuration
public class StoreConverterConfig {

    @Bean
    public XmlMarshaller<StoreBatch> storeMarshaller() {
        return MarshallerFactory.createStoreMarshaller();
    }

    @Bean
    public TxtReader<StoreDatDTO> storeTxtReader() {
        return ReaderFactory.createLayoutTiendaReader();
    }

    @Bean
    public Mapper<StoreDatDTO, EnactorStoreXML> storeXmlMapper() {
        return new StoreDatRecordMapper();
    }

    @Bean
    public BatchMapper<StoreDatDTO, StoreBatch> storeBatchMapper(
            Mapper<StoreDatDTO, EnactorStoreXML> storeXmlMapper) {
        return new AbstractBatchMapper<>(storeXmlMapper, StoreBatch::new, StoreBatch::setBatches);
    }

    @Bean
    public TXTtoXMLService storeTxtConverter(TxtReader<StoreDatDTO> storeTxtReader,
                                             BatchMapper<StoreDatDTO, StoreBatch> storeBatchMapper,
                                             XmlMarshaller<StoreBatch> storeMarshaller) {
        return new TXTtoXMLServiceImpl<>(storeTxtReader, storeBatchMapper, storeMarshaller);
    }

    @Bean
    public EntityService store(TXTtoXMLService storeTxtConverter, XmlPoster xmlPoster) {
        return new EntityServiceImpl(storeTxtConverter::process, xmlPoster, "stores");
    }
}
