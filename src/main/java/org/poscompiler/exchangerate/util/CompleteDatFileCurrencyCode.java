package org.poscompiler.exchangerate.util;

import org.poscompiler.core.Constants;

import java.util.HashMap;
import java.util.Map;

public abstract class CompleteDatFileCurrencyCode {
    public static String completeCurrency(String code) {
        Map<String, String> codes = new HashMap<>();
        codes.put(Constants.SAP_CURRENCY_CODE_BELIZE_DOLLAR, Constants.ISO_CURRENCY_CODE_BELIZE_DOLLAR);
        codes.put(Constants.SAP_CURRENCY_CODE_CANADIAN_DOLLAR, Constants.ISO_CURRENCY_CODE_CANADIAN_DOLLAR);
        codes.put(Constants.SAP_CURRENCY_CODE_EURO, Constants.ISO_CURRENCY_CODE_EURO);
        codes.put(Constants.SAP_CURRENCY_CODE_QUETZAL, Constants.ISO_CURRENCY_CODE_QUETZAL);
        codes.put(Constants.SAP_CURRENCY_CODE_US_DOLLAR, Constants.ISO_CURRENCY_CODE_US_DOLLAR);
        return codes.get(code);
    }
}
