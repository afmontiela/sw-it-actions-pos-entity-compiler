package org.poscompiler.prices.mapper;

import org.poscompiler.core.mapper.Mapper;
import org.poscompiler.prices.binding.EnactorProductPrice;
import org.poscompiler.prices.binding.EnactorProductPrice.PriceGroupIdXML;
import org.poscompiler.prices.dto.ProductPriceDatDTO;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public class ProductPriceDatRecordMapper implements Mapper<ProductPriceDatDTO, EnactorProductPrice> {

    private static final DateTimeFormatter SAP_DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final String HARDCODED_PRICE_TYPE = "R";
    private static final String HARDCODED_PRICE_GROUP_VALUE = "EPL";
    private static final String BORDER_PRICE_GROUP_VALUE = "EPLF";
    private static final java.util.Set<String> BORDER_TAXM1_VALUES = java.util.Set.of("1", "3");
    private static final int BORDER_REDUCTION_NUMERATOR = 108;
    private static final int BORDER_REDUCTION_DENOMINATOR = 116;
    private static final String HARDCODED_VARIANT_GROUP_ID = "All";
    private static final String HARDCODED_VARIANT_GROUP_TYPE_ID = "region";
    private static final String HARDCODED_GROUP_HIERARCHY_ID = "ALL";
    private static final String HARDCODED_GROUP_TYPE_ID = "priceGroup";
    private static final String CURRENCY_MXP = "MXP";
    private static final String CURRENCY_MXN = "MXN";
    private static final String OPEN_DATE_00000000 = "00000000";
    private static final String DEFAULT_END_DATE = "99991231";

    @Override
    public EnactorProductPrice mapToXML(ProductPriceDatDTO record) {
        if (record == null) {
            return null;
        }

        EnactorProductPrice enactorProductPrice = new EnactorProductPrice();

        // 1. Mapeo directo del SKU
        enactorProductPrice.setProductId(record.getMatnr() != null ? record.getMatnr().trim() : null);

        // 2. locationId: Elemento vacío según ERF (Sección 4.1)
        // enactorProductPrice.setLocationId("");

        // 3. priceGroupId: EPL por defecto; EPLF cuando TAXM1 indica IVA activo
        //    (precio fronterizo -> grupo de precios de zona fronteriza)
        boolean borderPrice = isBorderPrice(record.getTaxm1());
        PriceGroupIdXML priceGroupId = new PriceGroupIdXML();
        priceGroupId.setValue(borderPrice ? BORDER_PRICE_GROUP_VALUE : HARDCODED_PRICE_GROUP_VALUE);
        priceGroupId.setVariantGroupHierarchyId(HARDCODED_VARIANT_GROUP_ID);
        priceGroupId.setVariantGroupId(HARDCODED_VARIANT_GROUP_ID);
        priceGroupId.setVariantGroupTypeId(HARDCODED_VARIANT_GROUP_TYPE_ID);
        priceGroupId.setGroupHierarchyId(HARDCODED_GROUP_HIERARCHY_ID);
        priceGroupId.setGroupTypeId(HARDCODED_GROUP_TYPE_ID);
        enactorProductPrice.setPriceGroupId(priceGroupId);

        // 4. currencyId: CA-01 Conversión MXP -> MXN
        enactorProductPrice.setCurrencyId(mapCurrency(record.getKonwa()));

        // 5. Fechas de vigencia: CA-03 Transformación YYYYMMDD -> LocalDateTime
        //    endDate siempre emitido; DATBI 00000000 -> 9999-12-31 (vigencia abierta)
        enactorProductPrice.setStartDate(parseSapDate(record.getDatab()));
        // enactorProductPrice.setEndDate(parseEndDate(record.getDatbi()));

        // 6. priceType: Hardcoded R (Regular Price)
        enactorProductPrice.setPriceType(HARDCODED_PRICE_TYPE);

        // 7. price: CA-02 Conversión a centavos enteros (sin puntos ni comas);
        //    precio fronterizo -> reducción fiscal 6.896552% (de 16% a 8% de IVA)

        if (record.getBloqueo().equals("99")) {
            enactorProductPrice.setPrice("0");
        } else {
            enactorProductPrice.setPrice(formatPriceToCents(record.getKbetr(), borderPrice));
        }

        return enactorProductPrice;
    }

    /**
     * Un precio es fronterizo cuando el producto tiene IVA activo en TAXM1
     * (valores 1 o 3 según MLAN-TAXM1). TAXM1=0 (exento/sin IVA) no aplica.
     */
    private boolean isBorderPrice(String taxm1) {
        return taxm1 != null && BORDER_TAXM1_VALUES.contains(taxm1.trim());
    }

    /**
     * CA-01: Convierte la clave de moneda SAP. Transforma MXP en MXN.
     */
    private String mapCurrency(String currency) {
        if (currency == null || currency.trim().isEmpty()) {
            return null;
        }
        String trimmedCurrency = currency.trim();
        return CURRENCY_MXP.equalsIgnoreCase(trimmedCurrency) ? CURRENCY_MXN : trimmedCurrency;
    }

    /**
     * CA-03: Convierte cadenas de fecha DATS de SAP (YYYYMMDD) a LocalDateTime (00:00:00).
     */
    private LocalDateTime parseSapDate(String dateStr) {
        if (dateStr == null || dateStr.trim().isEmpty() || dateStr.trim().equals(OPEN_DATE_00000000)) {
            return null;
        }
        try {
            LocalDate localDate = LocalDate.parse(dateStr.trim(), SAP_DATE_FORMATTER);
            return localDate.atStartOfDay();
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * endDate siempre se emite. DATBI vacío o 00000000 (delta de baja/vigencia abierta)
     * se mapea a 9999-12-31 para asegurar la validez del XML.
     */
    private LocalDateTime parseEndDate(String dateStr) {
        if (dateStr == null || dateStr.trim().isEmpty() || dateStr.trim().equals(OPEN_DATE_00000000)) {
            return parseSapDate(DEFAULT_END_DATE);
        }
        return parseSapDate(dateStr);
    }

    /**
     * CA-02: Convierte importes monetarios con decimales a formato entero en centavos.
     * Ejemplo: "2599.00" o "2,599.00" -> "259900"
     * <p>Si el precio es fronterizo (TAXM1 1/3), aplica la reducción fiscal de IVA
     * del 16% al 8% ({@code 8/16 = 0.93103448} = -6.896552%) sobre el importe
     * recibido de SAP antes de la conversión a centavos.</p>
     */
    private String formatPriceToCents(String priceStr, boolean borderPrice) {
        if (priceStr == null || priceStr.trim().isEmpty()) {
            return null;
        }
        try {
            // Limpiar posibles comas de miles y espacios
            String sanitizedPrice = priceStr.trim().replace(",", "");
            BigDecimal amount = new BigDecimal(sanitizedPrice);

            if (borderPrice) {
                // Reducción fiscal 16% -> 8%: multiplicar por 108/116 (= -6.896552%)
                amount = amount.multiply(BigDecimal.valueOf(BORDER_REDUCTION_NUMERATOR))
                        .divide(BigDecimal.valueOf(BORDER_REDUCTION_DENOMINATOR), RoundingMode.HALF_UP);
            }

            // Multiplicar por 100 para obtener centavos enteros
            BigDecimal cents = amount.multiply(BigDecimal.valueOf(100)).setScale(0, RoundingMode.HALF_UP);
            return cents.toPlainString();
        } catch (Exception e) {
            return null;
        }
    }
}
