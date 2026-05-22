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

public class JaxbXmlMarshaller<T> implements XmlMarshaller<T> {

    private final Class<T> type;
    private final StoreNamespaceDecorator namespaceDecorator;

    public JaxbXmlMarshaller(Class<T> type) {
        this.type = type;
        this.namespaceDecorator = new StoreNamespaceDecorator();
    }

    JaxbXmlMarshaller(Class<T> type, StoreNamespaceDecorator namespaceDecorator) {
        this.type = type;
        this.namespaceDecorator = namespaceDecorator;
    }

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