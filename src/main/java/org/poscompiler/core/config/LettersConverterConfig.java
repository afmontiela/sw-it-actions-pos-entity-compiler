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
import org.poscompiler.letters.binding.EnactorLetterGroup;
import org.poscompiler.letters.binding.LetterGroupBatch;
import org.poscompiler.letters.dto.LetterGroupDatDTO;
import org.poscompiler.letters.mapper.LetterGroupDatRecordMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring wiring for the letters (DAT) conversion pipeline.
 * <p>
 * The {@link EntityService} bean is named {@code letters} so that Spring
 * injects it into the {@code Map<String, EntityService>} keyed by entity flag.
 * </p>
 */
@Configuration
public class LettersConverterConfig {

    @Bean
    public XmlMarshaller<LetterGroupBatch> letterGroupMarshaller() {
        return MarshallerFactory.createLetterGroupMarshaller();
    }

    @Bean
    public TxtReader<LetterGroupDatDTO> letterGroupTxtReader() {
        return ReaderFactory.createLayoutLetterReader();
    }

    @Bean
    public Mapper<LetterGroupDatDTO, EnactorLetterGroup> letterGroupXmlMapper() {
        return new LetterGroupDatRecordMapper();
    }

    @Bean
    public BatchMapper<LetterGroupDatDTO, LetterGroupBatch> letterGroupBatchMapper(
            Mapper<LetterGroupDatDTO, EnactorLetterGroup> letterGroupXmlMapper) {
        return new AbstractBatchMapper<>(letterGroupXmlMapper,
                LetterGroupBatch::new, LetterGroupBatch::setBatches);
    }

    @Bean
    public TXTtoXMLService letterGroupTxtConverter(
            TxtReader<LetterGroupDatDTO> letterGroupTxtReader,
            BatchMapper<LetterGroupDatDTO, LetterGroupBatch> letterGroupBatchMapper,
            XmlMarshaller<LetterGroupBatch> letterGroupMarshaller) {
        return new TXTtoXMLServiceImpl<>(letterGroupTxtReader,
                letterGroupBatchMapper, letterGroupMarshaller);
    }

    @Bean
    public EntityService letters(TXTtoXMLService letterGroupTxtConverter, XmlPoster xmlPoster) {
        return new EntityServiceImpl(letterGroupTxtConverter::process, xmlPoster, "letters");
    }
}
