package org.poscompiler.service.impl;

import org.poscompiler.model.UserBatch;
import org.poscompiler.service.XmlMarshaller;

import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.JAXBException;
import jakarta.xml.bind.Marshaller;

import javax.xml.XMLConstants;
import javax.xml.validation.Schema;
import javax.xml.validation.SchemaFactory;
import java.io.File;

public class JaxbXmlMarshaller implements XmlMarshaller {

    @Override
    public void marshal(UserBatch batch, String xsdPath, String outputPath) {
        try {
            JAXBContext context = JAXBContext.newInstance(UserBatch.class);
            Marshaller marshaller = context.createMarshaller();

            SchemaFactory sf = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI);
            Schema schema = sf.newSchema(new File(xsdPath));
            marshaller.setSchema(schema);

            marshaller.setProperty(Marshaller.JAXB_FORMATTED_OUTPUT, true);
            marshaller.marshal(batch, new File(outputPath));

            System.out.println("Conversion successful: " + outputPath);
        } catch (JAXBException e) {
            throw new RuntimeException("Error marshalling XML: " + e.getMessage(), e);
        } catch (Exception e) {
            throw new RuntimeException("Error during XML processing: " + e.getMessage(), e);
        }
    }
}
