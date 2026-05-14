package org.poscompiler.service.impl;

import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.JAXBException;
import jakarta.xml.bind.Marshaller;
import org.poscompiler.service.XmlMarshaller;

import javax.xml.XMLConstants;
import javax.xml.validation.Schema;
import javax.xml.validation.SchemaFactory;
import java.io.File;

public class JaxbXmlMarshaller<T> implements XmlMarshaller<T> {

    private final Class<T> type;

    // Al instanciar, le decimos qué clase va a manejar (ej. UserBatch.class o StoreXML.class)
    public JaxbXmlMarshaller(Class<T> type) {
        this.type = type;
    }

    @Override
    public void marshal(T data, String xsdPath, String outputPath) {
        try {
            // Usamos el tipo dinámico
            JAXBContext context = JAXBContext.newInstance(type);
            Marshaller marshaller = context.createMarshaller();

            // Validación con XSD
            SchemaFactory sf = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI);
            Schema schema = sf.newSchema(new File(xsdPath));
            marshaller.setSchema(schema);

            // Propiedades de formato
            marshaller.setProperty(Marshaller.JAXB_FORMATTED_OUTPUT, true);

            // Marshalling al archivo de salida
            marshaller.marshal(data, new File(outputPath));

            System.out.println("Conversion successful for " + type.getSimpleName() + ": " + outputPath);

        } catch (JAXBException e) {
            throw new RuntimeException("Error marshalling " + type.getSimpleName() + ": " + e.getMessage(), e);
        } catch (Exception e) {
            throw new RuntimeException("Error during XML processing: " + e.getMessage(), e);
        }
    }
}