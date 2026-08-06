package org.poscompiler.core.config;

import org.poscompiler.commercialhierarchy.binding.CommercialHierarchyBatch;
import org.poscompiler.commercialhierarchy.binding.EnactorMmGroupXML;
import org.poscompiler.commercialhierarchy.dto.CommercialHierarchyDatDTO;
import org.poscompiler.commercialhierarchy.mapper.MmGroupDatRecordMapper;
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
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring wiring for the commercial hierarchy (DAT) conversion pipeline.
 * <p>
 * Replaces {@code ConverterFactory#createCommercialHierarchyConverter()}. The
 * {@link EntityService} bean is named {@code commercialhierarchy} so that Spring
 * injects it into the {@code Map<String, EntityService>} keyed by entity flag.
 * </p>
 */
@Configuration
public class CommercialHierarchyConverterConfig {

    @Bean
    public XmlMarshaller<CommercialHierarchyBatch> mmGroupMarshaller() {
        return MarshallerFactory.createMmGroupMarshaller();
    }

    @Bean
    public TxtReader<CommercialHierarchyDatDTO> mmGroupTxtReader() {
        return ReaderFactory.createLayoutMmGroupReader();
    }

    @Bean
    public Mapper<CommercialHierarchyDatDTO, EnactorMmGroupXML> mmGroupXmlMapper() {
        return new MmGroupDatRecordMapper();
    }

    @Bean
    public BatchMapper<CommercialHierarchyDatDTO, CommercialHierarchyBatch> mmGroupBatchMapper(
            Mapper<CommercialHierarchyDatDTO, EnactorMmGroupXML> mmGroupXmlMapper) {
        return new AbstractBatchMapper<>(mmGroupXmlMapper,
                CommercialHierarchyBatch::new, CommercialHierarchyBatch::setBatches);
    }

    @Bean
    public TXTtoXMLService mmGroupTxtConverter(
            TxtReader<CommercialHierarchyDatDTO> mmGroupTxtReader,
            BatchMapper<CommercialHierarchyDatDTO, CommercialHierarchyBatch> mmGroupBatchMapper,
            XmlMarshaller<CommercialHierarchyBatch> mmGroupMarshaller) {
        return new TXTtoXMLServiceImpl<>(mmGroupTxtReader,
                mmGroupBatchMapper, mmGroupMarshaller);
    }

    @Bean
    public EntityService commercialhierarchy(TXTtoXMLService mmGroupTxtConverter, XmlPoster xmlPoster) {
        return new EntityServiceImpl(mmGroupTxtConverter::process, xmlPoster, "mmgroups");
    }
}
