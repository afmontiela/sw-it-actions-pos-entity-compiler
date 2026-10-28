package org.poscompiler.prices.binding;

import jakarta.xml.bind.annotation.adapters.XmlAdapter;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

/**
 * JAXB adapter for serializing {@link LocalDateTime} as ISO 8601 with
 * timezone {@code yyyy-MM-ddTHH:mm:ss.SSSZ} (CA-03 of the ERF), using the
 * {@code America/Mexico_City} zone as configured by the integration.
 */
public class LocalDateTimeOffsetAdapter extends XmlAdapter<String, LocalDateTime> {

    public static final ZoneId MEXICO_CITY_ZONE = ZoneId.of("America/Mexico_City");

    private static final DateTimeFormatter FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSxxx");

    @Override
    public String marshal(LocalDateTime v) {
        if (v == null) {
            return null;
        }
        ZonedDateTime zoned = v.atZone(MEXICO_CITY_ZONE);
        return zoned.format(FORMATTER);
    }

    @Override
    public LocalDateTime unmarshal(String v) {
        return v == null || v.isEmpty() ? null : LocalDateTime.parse(v, DateTimeFormatter.ISO_DATE_TIME);
    }
}