package org.poscompiler.service.impl;

import java.util.Random;

import com.opencsv.CSVReader;
import org.poscompiler.dto.LayoutPOS;
import org.poscompiler.model.*;
import org.poscompiler.service.CsvConverter;

import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.Marshaller;
import org.poscompiler.service.ProfileRoleService;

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

        ProfileRoleService profileRoleService = new ProfileRoleServiceDictImpl();

        Random rand = new Random();
        String idRandom = String.valueOf(rand.nextInt(1000000, 9999999));

        try (CSVReader reader = new CSVReader(new FileReader(csvPath))) {

            String[] line;
            reader.readNext(); // Saltar encabezados

            UserBatch batch = new UserBatch();
            List<UserXML> userList = new ArrayList<>();

            while ((line = reader.readNext()) != null) {
                LayoutPOS dto = new LayoutPOS(line);

                // 1. Creamos el UserXML (los datos reales)
                UserXML userXml = new UserXML();
                userXml.setUserId(idRandom);
                userXml.setPassword("V8Cia+9N5eDyzBOTmQzp12WHkSgMMKWWLE6cYhlC3Kw=zO8JKWDpTdQ=");
                userXml.setLocationId("0261");
                userXml.setEmployeeId(idRandom);

                userXml.setTemplateKey(
                        profileRoleService.getProfileRole(dto.getApplicationTemplateId())
                                .getPerfilUserTemplate()
                );



                UserNameXml name = new UserNameXml();
                name.setSurname(dto.getUserName());
                userXml.setUserName(name);

                userXml.setAddress(new AddressXML());
                // Para los 7 días de la semana:
                List<TimePeriodXML> periods = new ArrayList<>();
                for (int i = 1; i <= 7; i++) {
                    TimePeriodXML tp = new TimePeriodXML();
                    tp.setDayOfWeek(String.valueOf(i));
                    periods.add(tp);
                }
                userXml.setTimePeriod(periods);

                // Agregamos el template a la lista
                userList.add(userXml);
            }

            // Seteamos la lista de templates al Batch
            batch.setUsers(userList);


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