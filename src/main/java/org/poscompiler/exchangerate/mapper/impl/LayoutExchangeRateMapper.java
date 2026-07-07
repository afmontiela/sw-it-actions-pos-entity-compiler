package org.poscompiler.exchangerate.mapper.impl;

import org.poscompiler.exchangerate.binding.EnactorExchangeRateXML;
import org.poscompiler.exchangerate.dto.ExchangeRateDTO;
import org.poscompiler.exchangerate.mapper.ExchangeRateMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalUnit;
import java.util.ArrayList;
import java.util.List;

public class LayoutExchangeRateMapper implements ExchangeRateMapper {

    @Override
    public List<EnactorExchangeRateXML> mapToList(List<ExchangeRateDTO> records) {
        List<EnactorExchangeRateXML> batches = new ArrayList<>(records.size());
        for (ExchangeRateDTO record : records) {
            batches.add(maptoSingle(record));
        }
        return batches;
    }

    @Override
    public EnactorExchangeRateXML maptoSingle(ExchangeRateDTO record) {
        EnactorExchangeRateXML enactorExchangeRateXML = new EnactorExchangeRateXML();
        enactorExchangeRateXML.setFromCurrencyId(record.getCurrencyCode());
        enactorExchangeRateXML.setToCurrencyId("MXN");
        enactorExchangeRateXML.setStartDate(LocalDateTime.now());
        enactorExchangeRateXML.setEndDate(LocalDateTime.now().plus(1, ChronoUnit.HALF_DAYS ));

        BigDecimal sellRate = new BigDecimal(record.getUnit())
                .divide(new BigDecimal(record.getRate()), 6, RoundingMode.HALF_UP);
        enactorExchangeRateXML.setSellRate(sellRate.toPlainString());
        return enactorExchangeRateXML;
    }
}
