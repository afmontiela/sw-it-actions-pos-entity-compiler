package org.poscompiler.core;

import java.time.LocalDateTime;

/**
 * Central constants for the POS compiler.
 * <p>
 * Groups default values for Enactor entities, API paths, HTTP headers,
 * and CLI configuration.
 * </p>
 */
public abstract class Constants {

    /** Default empty value for optional Enactor output fields. */
    public static final String PLACE_HOLDER_ENACTOR_OUTPUT = "";
    /** Default password hash (123456). */
    public static final String DEFAULT_PASSWORD_HASHED = "V8Cia+9N5eDyzBOTmQzp12WHkSgMMKWWLE6cYhlC3Kw=zO8JKWDpTdQ=";
    /** Default location ID (BANANA REPUBLIC). */
    public static final String DEFAULT_LOCATION_ID = "0261";
    /** Default display name for testing. */
    public static final String DEFAULT_DISPLAY_NAME = "Test DisplayName";

    /**
     * Exchange rate
     */
    public static final String TO_CURRENCY_ID = "MXN";
    public static final LocalDateTime START_DATE = LocalDateTime.now();
    public static final LocalDateTime END_DATE = LocalDateTime.of(9999, 12, 1, 23, 0, 0);
    public static final String ISO_CURRENCY_CODE_BELIZE_DOLLAR = "BZD";
    public static final String ISO_CURRENCY_CODE_CANADIAN_DOLLAR = "CAD";
    public static final String ISO_CURRENCY_CODE_EURO = "EUR";
    public static final String ISO_CURRENCY_CODE_QUETZAL = "GTQ";
    public static final String ISO_CURRENCY_CODE_US_DOLLAR = "USD";
    public static final String SAP_CURRENCY_CODE_BELIZE_DOLLAR = "DB";
    public static final String SAP_CURRENCY_CODE_CANADIAN_DOLLAR = "DC";
    public static final String SAP_CURRENCY_CODE_EURO = "EU";
    public static final String SAP_CURRENCY_CODE_QUETZAL = "QT";
    public static final String SAP_CURRENCY_CODE_US_DOLLAR = "US";

    /**
     * Stores
     */


    /** Base URL for the Enactor REST API. */
    public static final String API_ENACTOR_URL = "http://localhost:39833/WebRestApi/rest";
    /** Configuration import endpoint path. */
    public static final String API_ENACTOR_URL_IMPORT = "/configuration/import/";
    /** Parameter to disable async import. */
    public static final String API_ENACTOR_URL_ASYNC_FALSE = "?async=false";

    /** Content-Type for XML uploads. */
    public static final String API_ENACTOR_HEADER_CONTENT_TYPE_XML = "application/xml";

    /** CLI flag prefix ({@code -D}). */
    public static final String CLI_FLAG_STARTED = "-D";
    /** Key-value separator in flags ({@code =}). */
    public static final String CLI_FLAG_EQUAL = "=";
    /** Entity flag name ({@code entity}). */
    public static final String CLI_FLAG_FIELD = "entity";
    /** Default value when no entity is specified. */
    public static final String CLI_FLAG_ENTITY_UNKNOWN = "unknown";
    /** Post flag name ({@code post}). */
    public static final String CLI_FLAG_SHOULD_POST = "post";
    /** Default value for the post flag. */
    public static final String CLI_FLAG_SHOULD_POST_DEFAULT_VALUE = "false";
    /** Maximum tokens when splitting a flag. */
    public static final Integer CLI_FLAG_LEN = 2;
    /** Start index for extracting key-value from a flag. */
    public static final Integer CLI_FLAG_START_INDEX = 2;
}
