package org.poscompiler;

import org.poscompiler.dto.LayoutPOS;
import org.poscompiler.factory.MarshallerFactory;
import org.poscompiler.model.UserBatch;
import org.poscompiler.service.*;
import org.poscompiler.service.impl.*;

import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.io.File;

public class Main {

    public static void main(String[] args) {
        if (args.length != 3) {
            System.err.println("Use: java -jar pos-compiler.jar -Dentity=<value> <csvPath> <xsdPath> <outputDir>");
            System.exit(1);
        }

        String entity = System.getProperty("entity", "8080");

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
        XmlMarshaller<UserBatch> marshaller = MarshallerFactory.createUserMarshaller();

        // 1. Dependencias de bajo nivel
        ProfileRoleService profileService = new ProfileRoleServiceDictImpl();

        // 2. Tu Mapper de lógica de negocio (el que ya tenías)
        UserMapper userMapper = new LayoutPosUserMapper(profileService);

        // 3. El BatchMapper que envuelve al anterior
        BatchMapper<LayoutPOS, UserBatch> batchMapper = new UserBatchMapper(userMapper);

        // 4. El lector de CSV
        CsvReader<LayoutPOS> reader = new OpenCsvReader();

        // 5. El servicio genérico orquestando todo
        return new CSVtoXMLService<>(reader, batchMapper, marshaller);
    }

    private static String buildOutputPath(String outputDir) {
        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
        String fileName = "output_" + timestamp + ".xml";
        return Paths.get(outputDir, fileName).toString();
    }
}
