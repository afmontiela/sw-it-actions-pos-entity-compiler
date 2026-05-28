package org.poscompiler.core;

public abstract class Constants {

    /*
        Enactor
    */
    public static final String PLACE_HOLDER_ENACTOR_OUTPUT = "";
    public static final String DEFAULT_PASSWORD_HASHED = "V8Cia+9N5eDyzBOTmQzp12WHkSgMMKWWLE6cYhlC3Kw=zO8JKWDpTdQ="; // 123456
    public static final String DEFAULT_LOCATION_ID = "0261"; // BANANA REPUBLIC
    public static final String DEFAULT_DISPLAY_NAME = "Test DisplayName";

    /*
        ENACTOR API PATHs
     */
    public static final String API_ENACTOR_URL = "http://localhost:39833/WebRestApi/rest";
    public static final String API_ENACTOR_URL_IMPORT = "/configuration/import/";
    public static final String API_ENACTOR_URL_ASYNC_FALSE = "?async=false";

    /*
        HEADERS API
     */
    public static final String API_ENACTOR_HEADER_CONTENT_TYPE_XML = "application/xml";

    /*
        CLI
    */
    public static final String CLI_FLAG_STARTED = "-D";
    public static final String CLI_FLAG_EQUAL = "=";
    public static final String CLI_FLAG_FIELD = "entity";
    public static final String CLI_FLAG_ENTITY_UNKNOWN = "unknown";
    public static final String CLI_FLAG_SHOULD_POST = "post";
    public static final String CLI_FLAG_SHOULD_POST_DEFAULT_VALUE = "false";
    public static final Integer CLI_FLAG_LEN = 2;
    public static final Integer CLI_FLAG_START_INDEX = 2;



}
