package org.poscompiler.service.impl;

import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.JAXBException;
import jakarta.xml.bind.Marshaller;
import org.poscompiler.service.XmlMarshaller;

import javax.xml.XMLConstants;
import javax.xml.validation.Schema;
import javax.xml.validation.SchemaFactory;
import java.io.File;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class JaxbXmlMarshaller<T> implements XmlMarshaller<T> {

    private final Class<T> type;

    public JaxbXmlMarshaller(Class<T> type) {
        this.type = type;
    }

    @Override
    public void marshal(T data, String xsdPath, String outputPath) {
        try {
            JAXBContext context = JAXBContext.newInstance(type);
            Marshaller marshaller = context.createMarshaller();

            if (xsdPath != null && !xsdPath.trim().isEmpty()) {
                SchemaFactory sf = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI);
                Schema schema = sf.newSchema(new File(xsdPath));
                marshaller.setSchema(schema);
            }

            marshaller.setProperty(Marshaller.JAXB_FORMATTED_OUTPUT, true);
            marshaller.setProperty(Marshaller.JAXB_ENCODING, "UTF-8");

            // 1. Serializamos el XML a memoria en un String temporal
            StringWriter stringWriter = new StringWriter();
            marshaller.marshal(data, stringWriter);
            String xmlContent = stringWriter.toString();

            // 2. DETECCIÓN Y NORMALIZACIÓN DE PREFIJOS (Garantiza el prefijo 'retail:')
            // Buscamos qué prefijo dinámico asignó JAXB al namespace de retail (ej: xmlns:ns2="...")
            Pattern prefixPattern = Pattern.compile("xmlns:(\\w+)=[\"']http://www.enactor.com/retail[\"']");
            Matcher prefixMatcher = prefixPattern.matcher(xmlContent);

            if (prefixMatcher.find()) {
                String actualPrefix = prefixMatcher.group(1);
                // Si JAXB usó algo distinto a 'retail' (como ns1, ns2, etc.), lo renombramos globalmente
                if (!"retail".equals(actualPrefix)) {
                    xmlContent = xmlContent.replace("<" + actualPrefix + ":", "<retail:");
                    xmlContent = xmlContent.replace("</" + actualPrefix + ":", "</retail:");
                }
            } else {
                // Caso alternativo: Si JAXB no usó prefijos (namespace por defecto), forzamos el prefijo 'retail:'
                if (!xmlContent.contains("<retail:store") && xmlContent.contains("<store")) {
                    String[] retailTags = {"store", "description", "locationType", "startDate", "locationAddress",
                            "organisation", "street1", "locationId", "isLive",
                            "customerForwarderSurcharge", "templateKey", "branchNumber",
                            "safe", "insuranceLimit", "safeId", "name"};
                    for (String tag : retailTags) {
                        xmlContent = xmlContent.replace("<" + tag, "<retail:" + tag);
                        xmlContent = xmlContent.replace("</" + tag + ">", "</retail:" + tag + ">");
                    }
                }
            }

            // 3. limpiar etiqueta <Batch>
            xmlContent = xmlContent.replaceAll("<(\\w+:)?Batch[^>]*>", "<Batch>");
            xmlContent = xmlContent.replaceAll("</(\\w+:)?Batch>", "</Batch>");

            // 4. INYECCIÓN DEL BLOQUE DE NAMESPACES EN CADA TIENDA
            String replacementStore = "<retail:store xmlns:htt=\"http://docs.oasis-open.org/ns/bpel4people/ws-humantask/types/200803\" xmlns:ns5=\"http://www.enactor.com/addressLookup/service\" xmlns:ns4=\"http://www.enactor.com/crm\" xmlns:ns14=\"http://www.enactor.com/crm/customerLoyalty/service\" xmlns:ns6=\"https://finanzonline.bmf.gv.at/rkdb\" xmlns:sref=\"http://docs.oasis-open.org/wsbpel/2.0/serviceref\" xmlns:tools=\"http://www.enactor.com/tools\" xmlns:ns8=\"http://www.enactor.com/retail/storedRetailTransaction/service\" xmlns:ns9=\"https://finanzonline.bmf.gv.at/fon/ws/session\" xmlns:hta=\"http://docs.oasis-open.org/ns/bpel4people/ws-humantask/api/200803\" xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" xmlns:core=\"http://www.enactor.com/core\" xmlns:ns15=\"http://www.enactor.com/retail/restaurantTableStatus/service\" xmlns:retail=\"http://www.enactor.com/retail\" xmlns:ns13=\"http://www.enactor.com/retail/storedRestaurantSaleTransaction/service\" xmlns:htd=\"http://docs.oasis-open.org/ns/bpel4people/ws-humantask/200803\">";

            // Planchamos la apertura  de cada tienda con tu cadena exacta
            xmlContent = xmlContent.replaceAll("<retail:store[^>]*>", replacementStore);

            // 5. Guardamos el archivo final ya procesado y estructurado
            Files.write(Paths.get(outputPath), xmlContent.getBytes(StandardCharsets.UTF_8));

            System.out.println("Conversion successful for " + type.getSimpleName() + ": " + outputPath);

        } catch (JAXBException e) {
            throw new RuntimeException("Error marshalling " + type.getSimpleName() + ": " + e.getMessage(), e);
        } catch (Exception e) {
            throw new RuntimeException("Error during XML processing: " + e.getMessage(), e);
        }
    }
}