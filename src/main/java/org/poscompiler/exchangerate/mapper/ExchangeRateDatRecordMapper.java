package org.poscompiler.exchangerate.mapper;

import org.poscompiler.core.Constants;
import org.poscompiler.core.mapper.Mapper;
import org.poscompiler.exchangerate.binding.EnactorExchangeRateXML;
import org.poscompiler.exchangerate.dto.ExchangeRateDatDTO;
import org.poscompiler.exchangerate.util.CompleteDatFileCurrencyCode;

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
        enactorExchangeRateXML.setFromCurrencyId(
                CompleteDatFileCurrencyCode.completeCurrency(record.getCurrencyCode())
        );
        enactorExchangeRateXML.setToCurrencyId(Constants.TO_CURRENCY_ID);
        enactorExchangeRateXML.setStartDate(Constants.START_DATE);
        enactorExchangeRateXML.setEndDate(Constants.END_DATE);
        enactorExchangeRateXML.setSellRate(record.getRate());
        return enactorExchangeRateXML;
    }
}
