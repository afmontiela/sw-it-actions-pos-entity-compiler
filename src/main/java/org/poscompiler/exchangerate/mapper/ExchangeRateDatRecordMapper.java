package org.poscompiler.exchangerate.mapper;

import org.poscompiler.core.mapper.Mapper;
import org.poscompiler.exchangerate.binding.EnactorExchangeRateXML;
import org.poscompiler.exchangerate.dto.ExchangeRateDatDTO;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/**
 * Implementation of {@link org.poscompiler.core.mapper.Mapper} that converts {@link ExchangeRateDatDTO} records
 * into {@link EnactorExchangeRateXML} JAXB objects.
 * <p>Computes the sell rate by dividing unit by rate with 6-decimal precision,
 * and sets hardcoded values for target currency (MXN) and date range (12 hours).</p>
 */
public class ExchangeRateDatRecordMapper implements Mapper<ExchangeRateDatDTO, EnactorExchangeRateXML> {

    @Override
    public EnactorExchangeRateXML mapToXML(ExchangeRateDatDTO record) {
        EnactorExchangeRateXML enactorExchangeRateXML = new EnactorExchangeRateXML();
        enactorExchangeRateXML.setFromCurrencyId(record.getCurrencyCode());
        enactorExchangeRateXML.setToCurrencyId("MXN");
        enactorExchangeRateXML.setStartDate(LocalDateTime.now());
        enactorExchangeRateXML.setEndDate(LocalDateTime.now().plus(1, ChronoUnit.HALF_DAYS));

        BigDecimal sellRate = new BigDecimal(record.getUnit())
                .divide(new BigDecimal(record.getRate()), 6, RoundingMode.HALF_UP);
        enactorExchangeRateXML.setSellRate(sellRate.toPlainString());
        return enactorExchangeRateXML;
    }
}
