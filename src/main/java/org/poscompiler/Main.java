package org.poscompiler;

import org.poscompiler.service.CsvConverter;
import org.poscompiler.service.impl.CSVtoXMLService;

public class Main {

    public static void main(String[] args) {
        // TODO: Leer desde linea de comandos
        String path = "C:\\Users\\afmontiela\\IdeaProjects\\pos-entity-compiler\\examples\\LayoutPOS\\00000001 Vendedor\\1550515287225.csv";

        // TODO: Cambiar rutas a relativas
        String xsdPath = "C:\\Users\\afmontiela\\IdeaProjects\\pos-entity-compiler\\src\\main\\resources\\schema\\user-schema.xsd";
        String output = "C:\\Users\\afmontiela\\IdeaProjects\\pos-entity-compiler\\examples\\output\\output.xml";

        CsvConverter converter = new CSVtoXMLService();
        converter.process(path, xsdPath, output);
    }
}