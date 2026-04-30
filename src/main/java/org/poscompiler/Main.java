package org.poscompiler;

import org.poscompiler.service.CsvConverter;
import org.poscompiler.service.impl.CSVtoXMLService;

import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public class Main {

    public static void main(String[] args) {

        if (args.length != 3) {
            System.err.println("Use: java -jar pos-compiler.jar <csvPath> <xsdPath> <outputDir>");
            System.exit(1);
        }

        String csvPath = args[0];
        String xsdPath = args[1];

        String outputDir = args[2];
        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
        String fileName = "output_" + timestamp + ".xml";
        String output = Paths.get(outputDir, fileName).toString();

        CsvConverter converter = new CSVtoXMLService();
        converter.process(csvPath, xsdPath, output);
    }
}