package org.poscompiler.core.config;

import org.poscompiler.core.factory.MarshallerFactory;
import org.poscompiler.core.factory.ReaderFactory;
import org.poscompiler.core.mapper.AbstractBatchMapper;
import org.poscompiler.core.mapper.BatchMapper;
import org.poscompiler.core.mapper.Mapper;
import org.poscompiler.core.service.CsvConverter;
import org.poscompiler.core.service.CsvReader;
import org.poscompiler.core.service.EntityService;
import org.poscompiler.core.service.XmlMarshaller;
import org.poscompiler.core.service.XmlPoster;
import org.poscompiler.core.service.impl.CSVtoXMLService;
import org.poscompiler.core.service.impl.EntityServiceImpl;
import org.poscompiler.core.service.impl.OpenCsvReader;
import org.poscompiler.user.binding.EnactorUserXML;
import org.poscompiler.user.binding.UserBatch;
import org.poscompiler.user.dto.UserCsvDTO;
import org.poscompiler.user.mapper.UserCsvRecordMapper;
import org.poscompiler.user.service.ProfileRoleService;
import org.poscompiler.user.service.impl.ProfileRoleServiceDictImpl;
import org.poscompiler.user.service.impl.UserCsvDtoToEnactorXmlMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.File;

/**
 * Spring wiring for the user (CSV) conversion pipeline.
 * <p>
 * Replaces {@code ConverterFactory#createUserConverter()}. The {@link EntityService}
 * bean is named {@code user} so that Spring injects it into the
 * {@code Map<String, EntityService>} keyed by entity flag.
 * </p>
 */
@Configuration
public class UserConverterConfig {

    @Bean
    public ProfileRoleService profileRoleService() {
        return new ProfileRoleServiceDictImpl();
    }

    @Bean
    public XmlMarshaller<UserBatch> userMarshaller() {
        return MarshallerFactory.createUserMarshaller();
    }

    @Bean
    public CsvReader<UserCsvDTO> userCsvReader() {
        return new OpenCsvReader<>(UserCsvRecordMapper::fromStringArray);
    }

    @Bean
    public Mapper<UserCsvDTO, EnactorUserXML> userXmlMapper(ProfileRoleService profileRoleService) {
        return new UserCsvDtoToEnactorXmlMapper(profileRoleService);
    }

    @Bean
    public BatchMapper<UserCsvDTO, UserBatch> userBatchMapper(
            Mapper<UserCsvDTO, EnactorUserXML> userXmlMapper) {
        return new AbstractBatchMapper<>(userXmlMapper, UserBatch::new, UserBatch::setUsers);
    }

    @Bean
    public CsvConverter userCsvConverter(CsvReader<UserCsvDTO> userCsvReader,
                                         BatchMapper<UserCsvDTO, UserBatch> userBatchMapper,
                                         XmlMarshaller<UserBatch> userMarshaller) {
        return new CSVtoXMLService<>(userCsvReader, userBatchMapper, userMarshaller);
    }

    @Bean
    public EntityService user(CsvConverter userCsvConverter, XmlPoster xmlPoster) {
        return new EntityServiceImpl(
                (inputPath, xsdPath, outputPath) -> {
                    File f = new File(inputPath);
                    if (f.isDirectory()) {
                        userCsvConverter.processFolder(inputPath, xsdPath, outputPath);
                    } else {
                        userCsvConverter.process(inputPath, xsdPath, outputPath);
                    }
                },
                xmlPoster,
                "users"
        );
    }
}
