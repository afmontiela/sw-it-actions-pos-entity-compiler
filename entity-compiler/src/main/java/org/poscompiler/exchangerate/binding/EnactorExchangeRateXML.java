package org.poscompiler.exchangerate.binding;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlType;
import jakarta.xml.bind.annotation.adapters.XmlJavaTypeAdapter;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.poscompiler.core.LocalDateTimeAdapter;

import java.time.LocalDateTime;

/**
 * JAXB binding representing an exchange rate XML element for the Enactor API.
 * <p>Maps currency conversion fields (fromCurrency, toCurrency, rates, dates) to
 * namespace-qualified XML elements under the {@code http://www.enactor.com/retail} namespace.</p>
 */
@Getter
@Setter
@NoArgsConstructor
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "exchangeRate", namespace = "http://www.enactor.com/retail")
public class EnactorExchangeRateXML {

    @XmlElement(name = "fromCurrencyId", namespace = "http://www.enactor.com/retail")
    private String fromCurrencyId;

    @XmlElement(name = "toCurrencyId", namespace = "http://www.enactor.com/retail")
    private String toCurrencyId;

    @XmlJavaTypeAdapter(LocalDateTimeAdapter.class)
    @XmlElement(name = "startDate", namespace = "http://www.enactor.com/retail")
    private LocalDateTime startDate;

    @XmlJavaTypeAdapter(LocalDateTimeAdapter.class)
    @XmlElement(name = "endDate", namespace = "http://www.enactor.com/retail")
    private LocalDateTime endDate;

    @XmlElement(name = "regionId", namespace = "http://www.enactor.com/retail")
    private String regionId;

    @XmlElement(name = "exchangeRateGroupId", namespace = "http://www.enactor.com/retail")
    private String exchangeRateGroupId;

    @XmlElement(name = "locationId", namespace = "http://www.enactor.com/retail")
    private String locationId;

    @XmlElement(name = "tenderId", namespace = "http://www.enactor.com/retail")
    private String tenderId;

    @XmlElement(name = "buyRate", namespace = "http://www.enactor.com/retail")
    private String buyRate;

    @XmlElement(name = "sellRate", namespace = "http://www.enactor.com/retail")
    private String sellRate;
}
