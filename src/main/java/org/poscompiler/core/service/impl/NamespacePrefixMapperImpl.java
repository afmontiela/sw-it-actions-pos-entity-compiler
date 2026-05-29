package org.poscompiler.core.service.impl;

import org.glassfish.jaxb.runtime.marshaller.NamespacePrefixMapper;

import java.util.Map;

/**
 * Namespace prefix mapping for JAXB.
 * <p>
 * Extends the GlassFish JAXB {@link NamespacePrefixMapper} to ensure
 * generated XML uses clean prefixes like {@code retail:} instead of
 * auto-generated {@code ns2:}, {@code ns3:}, etc.
 * </p>
 */
public class NamespacePrefixMapperImpl extends NamespacePrefixMapper {

    private static final Map<String, String> PREFIXES = Map.of(
            "http://www.enactor.com/retail", "retail",
            "http://www.enactor.com/core", "core",
            "http://www.w3.org/2001/XMLSchema-instance", "xsi"
    );

    @Override
    public String getPreferredPrefix(String namespaceUri, String suggestion, boolean requirePrefix) {
        return PREFIXES.getOrDefault(namespaceUri, suggestion);
    }
}
