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
import org.poscompiler.subbrands.binding.BrandBatch;
import org.poscompiler.subbrands.binding.EnactorBrand;
import org.poscompiler.subbrands.dto.SubbrandsDatDTO;
import org.poscompiler.subbrands.mapper.SubbrandDatRecordMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class SubbrandsConverterConfig {

    @Bean
    public XmlMarshaller<BrandBatch> brandMarshaller() {
        return MarshallerFactory.createBrandMarshaller();
    }

    @Bean
    public TxtReader<SubbrandsDatDTO> subbrandTxtReader() {
        return ReaderFactory.createLayoutSubbrandReader();
    }

    @Bean
    public Mapper<SubbrandsDatDTO, EnactorBrand> subbrandXmlMapper() {
        return new SubbrandDatRecordMapper();
    }

    @Bean
    public BatchMapper<SubbrandsDatDTO, BrandBatch> subbrandBatchMapper(
            Mapper<SubbrandsDatDTO, EnactorBrand> subbrandXmlMapper) {
        return new AbstractBatchMapper<>(subbrandXmlMapper, BrandBatch::new, BrandBatch::setBrands);
    }

    @Bean
    public TXTtoXMLService subbrandTxtConverter(TxtReader<SubbrandsDatDTO> subbrandTxtReader,
                                                BatchMapper<SubbrandsDatDTO, BrandBatch> subbrandBatchMapper,
                                                XmlMarshaller<BrandBatch> brandMarshaller) {
        return new TXTtoXMLServiceImpl<>(subbrandTxtReader, subbrandBatchMapper, brandMarshaller);
    }

    @Bean
    public EntityService subbrand(TXTtoXMLService subbrandTxtConverter, XmlPoster xmlPoster) {
        return new EntityServiceImpl(subbrandTxtConverter::process, xmlPoster, "subbrands");
    }
}
