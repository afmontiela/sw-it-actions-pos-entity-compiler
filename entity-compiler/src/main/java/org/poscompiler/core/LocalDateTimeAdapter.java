package org.poscompiler.core;

import jakarta.xml.bind.annotation.adapters.XmlAdapter;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * JAXB adapter for serializing/deserializing {@link LocalDateTime}
 * in ISO-8601 format ({@code yyyy-MM-ddTHH:mm:ss}).
 * <p>
 * Used by entity binding classes to meet the date format required
 * by the Enactor XSD schemas.
 * </p>
 */
public class LocalDateTimeAdapter extends XmlAdapter<String, LocalDateTime> {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    /**
     * @param v the ISO-8601 date string to unmarshal
     * @return the parsed {@link LocalDateTime}, or {@code null} if the input is null/empty
     */
    @Override
    public LocalDateTime unmarshal(String v) throws Exception {
        return v == null || v.isEmpty() ? null : LocalDateTime.parse(v, FORMATTER);
    }

    /**
     * @param v the {@link LocalDateTime} to marshal
     * @return the ISO-8601 formatted string, or {@code null} if the input is null
     */
    @Override
    public String marshal(LocalDateTime v) throws Exception {
        return v == null ? null : v.format(FORMATTER);
    }
}