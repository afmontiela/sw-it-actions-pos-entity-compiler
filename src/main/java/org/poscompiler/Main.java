package org.poscompiler;

import org.poscompiler.core.controller.ConsoleController;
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
        ConsoleController consoleController = new ConsoleController();
        consoleController.dispatch(args);
    }

   /*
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

     */
}
