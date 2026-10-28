package org.poscompiler.prices.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Data Transfer Object (DTO) for mapping product pricing records from SAP flat files (.DAT).
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@ToString
public class ProductPriceDatDTO {

    /**
     * MATNR: Código del Material / SKU.
     */
    private String matnr;

    /**
     * VKP0: Precio Base.
     */
    private String vkp0;

    /**
     * VKA0: Precio Venta.
     */
    private String vka0;

    /**
     * DATAB: Fecha inicio vigencia (YYYYMMDD).
     */
    private String datab;

    /**
     * DATBI: Fecha fin vigencia (YYYYMMDD).
     */
    private String datbi;

    /**
     * TAXM1: Indicador de impuesto IVA.
     */
    private String taxm1;

    /**
     * TAXM2: Indicador de impuesto IEPS.
     */
    private String taxm2;

    /**
     * TAXM4: Indicador de Impuesto Estatal.
     */
    private String taxm4;

    /**
     * KONWA: Clave de Moneda (ej. MXN, USD).
     */
    private String konwa;

    /**
     * BLOQUEO: Estatus de bloqueo de venta (ej. 99).
     */
    private String bloqueo;

    /**
     * MVGR4: Grupo de materiales 4 / Letra.
     */
    private String mvgr4;

    /**
     * KNUMH: Número del registro de condición (Folio único en SAP).
     */
    private String knumh;

    /**
     * KBETR: Importe / Precio de la condición con decimales.
     */
    private String kbetr;
}
