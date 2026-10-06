package org.poscompiler.exchangerate.util;

import org.poscompiler.core.Constants;

import java.util.Map;

public abstract class CompleteDatFileCurrencyCode {
    public static final Map<String, String> codes = Map.of(
            Constants.SAP_CURRENCY_CODE_BELIZE_DOLLAR, Constants.ISO_CURRENCY_CODE_BELIZE_DOLLAR,
            Constants.SAP_CURRENCY_CODE_CANADIAN_DOLLAR, Constants.ISO_CURRENCY_CODE_CANADIAN_DOLLAR,
            Constants.SAP_CURRENCY_CODE_EURO, Constants.ISO_CURRENCY_CODE_EURO,
            Constants.SAP_CURRENCY_CODE_QUETZAL, Constants.ISO_CURRENCY_CODE_QUETZAL,
            Constants.SAP_CURRENCY_CODE_US_DOLLAR, Constants.ISO_CURRENCY_CODE_US_DOLLAR
    );
}
