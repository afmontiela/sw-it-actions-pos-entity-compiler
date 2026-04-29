package org.poscompiler.service.impl;

import com.opencsv.CSVReader;
import org.poscompiler.dto.LayoutPOS;
import org.poscompiler.model.*;
import org.poscompiler.service.CsvConverter;

import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.Marshaller;
import javax.xml.XMLConstants;
import javax.xml.validation.Schema;
import javax.xml.validation.SchemaFactory;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.List;

public class CSVtoXMLService implements CsvConverter {

    @Override
    public void process(String csvPath, String xsdPath, String outputPath) {
        try (CSVReader reader = new CSVReader(new FileReader(csvPath))) {

            String[] line;
            reader.readNext(); // Saltar encabezados

            UserBatch batch = new UserBatch();
            List<UserXML> usersList = new ArrayList<>();

            while ((line = reader.readNext()) != null) {
                LayoutPOS dto = new LayoutPOS(line);

                UserXML userXml = new UserXML();
                // TODO: mover lógica DTO a otro lado...
                userXml.setUserId(dto.getUserId());
                userXml.setPassword(dto.getApplicationPassword());
                userXml.setLocationId(dto.getStore());

                // Mapeo de Nombre
                UserNameXml name = new UserNameXml();
                // TODO: Mover lógica de dto
                name.setSurname(dto.getUserName());
                userXml.setUserName(name);

                // Mapeo de Direccion, no existe en el .csv
                AddressXML addr = new AddressXML();
                userXml.setAddress(addr);

                // el campo role no existe en el .csv
                UserRoleXML role = new UserRoleXML();
                userXml.setRoleId(List.of(role));

                usersList.add(userXml);
            }
            batch.setUsers(usersList);

            // JAXB Marshalling
            JAXBContext context = JAXBContext.newInstance(UserBatch.class);
            Marshaller marshaller = context.createMarshaller();

            // Validación XSD
            SchemaFactory sf = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI);
            Schema schema = sf.newSchema(new File(xsdPath));
            marshaller.setSchema(schema);

            marshaller.setProperty(Marshaller.JAXB_FORMATTED_OUTPUT, true);
            marshaller.marshal(batch, new File(outputPath));

            System.out.println("Conversión exitosa: " + outputPath);

        } catch (Exception e) {
            System.err.println("Error: " + e.getMessage());
            e.printStackTrace();
        }
    }
}