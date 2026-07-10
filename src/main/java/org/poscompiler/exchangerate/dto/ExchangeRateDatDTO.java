package org.poscompiler.exchangerate.dto;

import lombok.*;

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