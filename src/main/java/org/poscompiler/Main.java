package org.poscompiler;

import org.poscompiler.core.service.*;
import org.poscompiler.core.service.impl.CSVtoXMLService;
import org.poscompiler.core.service.impl.OpenCsvReader;
import org.poscompiler.store.service.impl.LayoutStoreMapper;
import org.poscompiler.store.service.impl.StoreBatchMapper;
import org.poscompiler.user.dto.LayoutUserDTO;
import org.poscompiler.store.dto.LayoutTiendaDTO;
import org.poscompiler.core.factory.MarshallerFactory;
import org.poscompiler.core.factory.ReaderFactory;
import org.poscompiler.store.binding.StoreBatch;
import org.poscompiler.user.binding.UserBatch;
import org.poscompiler.user.service.ProfileRoleService;
import org.poscompiler.user.service.UserMapper;
import org.poscompiler.user.service.impl.LayoutPosUserMapper;
import org.poscompiler.user.service.impl.ProfileRoleServiceDictImpl;
import org.poscompiler.user.service.impl.UserBatchMapper;

import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.io.File;

public class Main {

    public static void main(String[] args) {
        String entity = resolveEntity(args);
        args = removeEntityFlags(args);

        switch (entity) {
            case "user", "users" -> {
                if (args.length < 3) {
                    usageAndExit(entity);
                }
                processUsers(args[0], args[1], args[2]);
            }
            case "store", "stores" -> {
                if (args.length < 3) {
                    usageAndExit(entity);
                }
                processStores(args[0], args[1], args[2]);
            }
            default -> {
                System.err.println("Invalid entity: " + entity + ". Use: user, store");
                System.exit(1);
            }
        }
    }

    private static String resolveEntity(String[] args) {
        for (String arg : args) {
            if (arg.startsWith("-Dentity=")) {
                return arg.substring("-Dentity=".length()).toLowerCase();
            }
        }
        return System.getProperty("entity", "all").toLowerCase();
    }

    private static String[] removeEntityFlags(String[] args) {
        return java.util.Arrays.stream(args)
                .filter(arg -> !arg.startsWith("-Dentity="))
                .toArray(String[]::new);
    }

    private static void usageAndExit(String entity) {
        String example = switch (entity) {
            case "user" -> "java -jar pos-compiler.jar -Dentity=user <csvPath> <xsdPath> <outputDir>";
            case "store" -> "java -jar pos-compiler.jar -Dentity=store <datPath> <xsdPath> <outputDir>";
            default -> "java -jar pos-compiler.jar -Dentity=user|store <path> <outputDir>";
        };
        System.err.println("Use: " + example);
        System.exit(1);
    }

    private static void processUsers(String csvPath, String xsdPath, String outputDir) {
        CsvConverter converter = buildConverter();
        String output = buildOutputPath(outputDir);

        File inputFile = new File(csvPath);
        if (inputFile.isDirectory()) {
            converter.processFolder(csvPath, xsdPath, output);
        } else {
            converter.process(csvPath, xsdPath, output);
        }
    }

    private static void processStores(String dataPath, String xsdPath, String outputDir) {
        TXTtoXMLService converter = buildTxtConverter();
        String output = buildOutputPath(outputDir);
        converter.process(dataPath, xsdPath, output);
    }

    private static TXTtoXMLService buildTxtConverter() {
        XmlMarshaller<StoreBatch> marshaller = MarshallerFactory.createStoreMarshaller();

        LayoutStoreMapper storeMapper = new LayoutStoreMapper();
        BatchMapper<LayoutTiendaDTO, StoreBatch> batchMapper = new StoreBatchMapper(storeMapper);

        TxtReader txtReader = ReaderFactory.createLayoutTiendaReader();

        return new OpenCsvReader.TXTtoXMLServiceImpl<>(txtReader, batchMapper, marshaller);
    }

    private static CsvConverter buildConverter() {
        XmlMarshaller<UserBatch> marshaller = MarshallerFactory.createUserMarshaller();

        ProfileRoleService profileService = new ProfileRoleServiceDictImpl();

        UserMapper userMapper = new LayoutPosUserMapper(profileService);

        BatchMapper<LayoutUserDTO, UserBatch> batchMapper = new UserBatchMapper(userMapper);

        CsvReader<LayoutUserDTO> reader = new OpenCsvReader();

        return new CSVtoXMLService(reader, batchMapper, marshaller);
    }

    private static String buildOutputPath(String outputDir) {
        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
        String fileName = "output_" + timestamp + ".xml";
        return Paths.get(outputDir, fileName).toString();
    }
}
