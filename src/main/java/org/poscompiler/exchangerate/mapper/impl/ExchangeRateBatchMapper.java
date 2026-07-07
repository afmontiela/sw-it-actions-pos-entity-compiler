package org.poscompiler.exchangerate.mapper.impl;

import org.poscompiler.core.service.BatchMapper;
import org.poscompiler.exchangerate.binding.EnactorExchangeRateXML;
import org.poscompiler.exchangerate.binding.ExchangeRateBatch;
import org.poscompiler.exchangerate.dto.ExchangeRateDTO;
import org.poscompiler.exchangerate.mapper.ExchangeRateMapper;

import java.util.List;

public class ExchangeRateBatchMapper implements BatchMapper<ExchangeRateDTO, ExchangeRateBatch> {

    private final ExchangeRateMapper exchangeRateMapper;

    public ExchangeRateBatchMapper(ExchangeRateMapper exchangeRateMapper) {
        this.exchangeRateMapper = exchangeRateMapper;
    }

    @Override
    public ExchangeRateBatch mapToBatch(List<ExchangeRateDTO> records) {
        List<EnactorExchangeRateXML> enactorExchangeRateXMLS = exchangeRateMapper.mapToList(records);
        ExchangeRateBatch exchangeRateBatch = new ExchangeRateBatch();
        exchangeRateBatch.setBatches(enactorExchangeRateXMLS);
        return exchangeRateBatch;
    }
}
