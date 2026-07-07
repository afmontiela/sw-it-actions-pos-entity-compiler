package org.poscompiler.exchangerate.dto;

import lombok.*;

import java.math.BigDecimal;

@Setter
@Getter
@Builder
@AllArgsConstructor
@NoArgsConstructor
@ToString
public class ExchangeRateDTO {
    private String currencyCode;
    private String rate;
    private String unit;
}