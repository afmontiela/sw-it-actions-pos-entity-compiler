package org.poscompiler.exchangerate.mapper;

import org.poscompiler.exchangerate.binding.EnactorExchangeRateXML;
import org.poscompiler.exchangerate.dto.ExchangeRateDTO;

import java.util.List;

// TODO: refactor these mappers in a single method
public interface ExchangeRateMapper {
    List<EnactorExchangeRateXML> mapToList(List<ExchangeRateDTO> records);
    EnactorExchangeRateXML maptoSingle(ExchangeRateDTO record);
}
