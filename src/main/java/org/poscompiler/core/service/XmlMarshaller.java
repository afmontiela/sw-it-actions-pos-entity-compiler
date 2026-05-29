package org.poscompiler.core.service;

/**
 * Generic interface for marshalling objects to XML.
 *
 * @param <T> the root object type to marshal (e.g. UserBatch, StoreBatch)
 */
public interface XmlMarshaller<T> {
    /**
     * Marshals an object to XML with optional XSD validation.
     *
     * @param data       the object to marshal
     * @param xsdPath    path to the XSD schema (nullable, skips validation if null/empty)
     * @param outputPath path for the generated XML file
     */
    void marshal(T data, String xsdPath, String outputPath);
}
