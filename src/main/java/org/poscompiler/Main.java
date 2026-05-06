package org.poscompiler;

import org.poscompiler.service.*;
import org.poscompiler.service.impl.*;

import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.io.File;

public class Main {

    public static void main(String[] args) {
        if (args.length != 3) {
            System.err.println("Use: java -jar pos-compiler.jar <csvPath> <xsdPath> <outputDir>");
            System.exit(1);
        }

        CsvConverter converter = buildConverter();

        String path = args[0];
        String xsdPath = args[1];
        String output = buildOutputPath(args[2]);

        File inputFile = new File(path);
        if (inputFile.isDirectory()) {
            converter.processFolder(path, xsdPath, output);
        } else {
            converter.process(path, xsdPath, output);
        }
    }

    private static CsvConverter buildConverter() {
        ProfileRoleService profileService = new ProfileRoleServiceDictImpl();

        UserMapper userMapper = new LayoutPosUserMapper(profileService);

        return new CSVtoXMLService(
                new OpenCsvReader(),
                userMapper,
                new JaxbXmlMarshaller()
        );
    }

    private static String buildOutputPath(String outputDir) {
        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
        String fileName = "output_" + timestamp + ".xml";
        return Paths.get(outputDir, fileName).toString();
    }
}
