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
import org.poscompiler.exchangerate.binding.EnactorExchangeRateXML;
import org.poscompiler.exchangerate.binding.ExchangeRateBatch;
import org.poscompiler.exchangerate.dto.ExchangeRateDatDTO;
import org.poscompiler.exchangerate.mapper.ExchangeRateDatRecordMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring wiring for the exchange rate (DAT) conversion pipeline.
 * <p>
 * Replaces {@code ConverterFactory#createExchangeRateConverter()}. The
 * {@link EntityService} bean is named {@code exchangerate} so that Spring injects
 * it into the {@code Map<String, EntityService>} keyed by entity flag.
 * </p>
 */
@Configuration
public class ExchangeRateConverterConfig {

    @Bean
    public XmlMarshaller<ExchangeRateBatch> exchangeRateMarshaller() {
        return MarshallerFactory.createExchangeMarshaller();
    }

    @Bean
    public TxtReader<ExchangeRateDatDTO> exchangeRateTxtReader() {
        return ReaderFactory.createLayoutExchangeRateReader();
    }

    @Bean
    public Mapper<ExchangeRateDatDTO, EnactorExchangeRateXML> exchangeRateXmlMapper() {
        return new ExchangeRateDatRecordMapper();
    }

    @Bean
    public BatchMapper<ExchangeRateDatDTO, ExchangeRateBatch> exchangeRateBatchMapper(
            Mapper<ExchangeRateDatDTO, EnactorExchangeRateXML> exchangeRateXmlMapper) {
        return new AbstractBatchMapper<>(exchangeRateXmlMapper,
                ExchangeRateBatch::new, ExchangeRateBatch::setBatches);
    }

    @Bean
    public TXTtoXMLService exchangeRateTxtConverter(
            TxtReader<ExchangeRateDatDTO> exchangeRateTxtReader,
            BatchMapper<ExchangeRateDatDTO, ExchangeRateBatch> exchangeRateBatchMapper,
            XmlMarshaller<ExchangeRateBatch> exchangeRateMarshaller) {
        return new TXTtoXMLServiceImpl<>(exchangeRateTxtReader,
                exchangeRateBatchMapper, exchangeRateMarshaller);
    }

    @Bean
    public EntityService exchangerate(TXTtoXMLService exchangeRateTxtConverter, XmlPoster xmlPoster) {
        return new EntityServiceImpl(exchangeRateTxtConverter::process, xmlPoster, "exchangerates");
    }
}
