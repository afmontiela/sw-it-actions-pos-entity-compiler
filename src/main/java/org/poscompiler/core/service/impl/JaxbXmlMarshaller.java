package org.poscompiler.core.service.impl;

import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.JAXBException;
import jakarta.xml.bind.Marshaller;
import org.poscompiler.core.service.XmlMarshaller;
import org.poscompiler.store.service.impl.StoreNamespaceDecorator;

import javax.xml.XMLConstants;
import javax.xml.validation.Schema;
import javax.xml.validation.SchemaFactory;
import java.io.File;
import java.nio.file.Paths;

/**
 * JAXB-based implementation of {@link XmlMarshaller}.
 * <p>
 * Configures the marshaller with indented output, UTF-8 encoding,
 * namespace prefix mapping, and optional XSD validation. If the type
 * belongs to the store domain, it applies a post-processing decorator
 * to inject additional namespaces.
 * </p>
 *
 * @param <T> the root object type to marshal
 */
public class JaxbXmlMarshaller<T> implements XmlMarshaller<T> {

    private final Class<T> type;
    private final StoreNamespaceDecorator namespaceDecorator;

    /**
     * @param type the batch class to marshal
     */
    public JaxbXmlMarshaller(Class<T> type) {
        this.type = type;
        this.namespaceDecorator = new StoreNamespaceDecorator();
    }

    /**
     * @param type                the batch class to marshal
     * @param namespaceDecorator  custom namespace decorator for store XML
     */
    JaxbXmlMarshaller(Class<T> type, StoreNamespaceDecorator namespaceDecorator) {
        this.type = type;
        this.namespaceDecorator = namespaceDecorator;
    }

    /**
     * Marshals the given object to XML with optional XSD validation and
     * post-processing for store namespaces.
     *
     * @param data       the object to marshal
     * @param xsdPath    path to the XSD schema (nullable)
     * @param outputPath path for the generated XML file
     */
    @Override
    public void marshal(T data, String xsdPath, String outputPath) {
        try {
            JAXBContext context = JAXBContext.newInstance(type);
            Marshaller marshaller = context.createMarshaller();

            marshaller.setProperty(Marshaller.JAXB_FORMATTED_OUTPUT, true);
            marshaller.setProperty(Marshaller.JAXB_ENCODING, "UTF-8");
            marshaller.setProperty("org.glassfish.jaxb.namespacePrefixMapper",
                    new NamespacePrefixMapperImpl());

            if (xsdPath != null && !xsdPath.trim().isEmpty()) {
                SchemaFactory sf = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI);
                Schema schema = sf.newSchema(new File(xsdPath));
                marshaller.setSchema(schema);
            }

            marshaller.marshal(data, new File(outputPath));

            if (namespaceDecorator.supports(type)) {
                namespaceDecorator.decorate(Paths.get(outputPath));
            }

            System.out.println("Conversion successful for " + type.getSimpleName() + ": " + outputPath);

        } catch (JAXBException e) {
            throw new RuntimeException("Error marshalling " + type.getSimpleName() + ": " + e.getMessage(), e);
        } catch (Exception e) {
            throw new RuntimeException("Error during XML processing: " + e.getMessage(), e);
        }
    }
}