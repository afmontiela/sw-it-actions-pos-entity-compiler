package org.poscompiler.exchangerate.binding;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlRootElement;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
@XmlRootElement(name = "Batch", namespace = "http://www.enactor.com/retail")
@XmlAccessorType(XmlAccessType.FIELD)
public class ExchangeRateBatch {
    @XmlElement(name = "exchangeRate", namespace = "http://www.enactor.com/retail")
    private List<EnactorExchangeRateXML> batches;
}
