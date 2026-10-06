package org.poscompiler.exchangerate.dto;

import lombok.*;

/**
 * DTO representing a raw exchange rate record parsed from a DAT file.
 * <p>Contains the currency code, rate, and unit fields extracted from the input file.</p>
 */
@Setter
@Getter
@Builder
@AllArgsConstructor
@NoArgsConstructor
@ToString
public class ExchangeRateDatDTO {
    private String currencyCode;
    private String rate;
    private String unit;
}