package org.poscompiler.core.config;

import org.poscompiler.core.factory.MarshallerFactory;
import org.poscompiler.core.factory.ReaderFactory;
import org.poscompiler.core.mapper.AbstractBatchMapper;
import org.poscompiler.core.mapper.BatchMapper;
import org.poscompiler.core.mapper.Mapper;
import org.poscompiler.core.service.EntityService;
import org.poscompiler.core.service.TXTtoXMLService;
import org.poscompiler.core.service.TxtReader;
import org.poscompiler.core.service.XmlMarshaller;
import org.poscompiler.core.service.XmlPoster;
import org.poscompiler.core.service.impl.EntityServiceImpl;
import org.poscompiler.core.service.impl.TXTtoXMLServiceImpl;
import org.poscompiler.employees.binding.EmployeeBatch;
import org.poscompiler.employees.binding.EnactorEmployee;
import org.poscompiler.employees.dto.EmployeeDTO;
import org.poscompiler.employees.mapper.EmployeeRecordMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class EmployeeConverterConfig {

    @Bean
    public XmlMarshaller<EmployeeBatch> employeeMarshaller() {
        return MarshallerFactory.createEmployeeMarshaller();
    }

    @Bean
    public TxtReader<EmployeeDTO> employeeTxtReader() {
        return ReaderFactory.createLayoutEmployeeReader();
    }

    @Bean
    public Mapper<EmployeeDTO, EnactorEmployee> employeeXmlMapper() {
        return new EmployeeRecordMapper();
    }

    @Bean
    public BatchMapper<EmployeeDTO, EmployeeBatch> employeeBatchMapper(
            Mapper<EmployeeDTO, EnactorEmployee> employeeXmlMapper) {
        return new AbstractBatchMapper<>(employeeXmlMapper, EmployeeBatch::new, EmployeeBatch::setEmployees);
    }

    @Bean
    public TXTtoXMLService employeeTxtConverter(TxtReader<EmployeeDTO> employeeTxtReader,
                                                BatchMapper<EmployeeDTO, EmployeeBatch> employeeBatchMapper,
                                                XmlMarshaller<EmployeeBatch> employeeMarshaller) {
        return new TXTtoXMLServiceImpl<>(employeeTxtReader, employeeBatchMapper, employeeMarshaller);
    }

    @Bean
    public EntityService employee(TXTtoXMLService employeeTxtConverter, XmlPoster xmlPoster) {
        return new EntityServiceImpl(employeeTxtConverter::process, xmlPoster, "employees");
    }
}
