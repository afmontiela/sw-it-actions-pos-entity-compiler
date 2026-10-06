# POS Entity Compiler

A Java project that converts POS Layout CSV files and store data files into XML Enactor format.

## Overview

This compiler transforms POS layout data into validated XML files using XSD schemas based on Enactor format.  
Supports **two entities**: **Users** (from CSV) and **Stores/Locations** (from DAT/TXT pipe-separated files).  
Entity selection via `-Dentity=user|store`.

## Features

- **CSV → XML (Users)**: Transforms CSV user data into structured Enactor XML
- **TXT/DAT → XML (Stores)**: Pipe-separated store data to Enactor location XML
- **Batch Processing**: Process entire folders of CSV files with multi-threaded execution
- **XSD Validation**: Validates output XML against entity-specific schemas
- **JAXB Marshalling**: Jakarta XML Bind 4.0 with namespace prefix control
- **SOLID Architecture**: Interface-driven design with generic `BatchMapper<I, O>` pipeline
- **Profile Role Mapping**: Maps 10 POS template IDs to Enactor profile roles
- **Externalized Configuration**: Store namespace declarations in `store-namespaces.properties`
- **Single Entity Mode**: Process only users or only stores via CLI flag

## Requirements

- Java 21+
- Maven 3.8+

## Build

```bash
mvn clean package
```

Generates a fat JAR with all dependencies at `target/pos-entity-compiler-1.0.0.jar`.

## Run

Use `-Dentity` to select the entity type. The flag can be set as a JVM system property or passed as a program argument.

### Users (`-Dentity=user`)

Processes a CSV file or a folder of CSV files containing POS user layouts.

```bash
java -jar target/pos-entity-compiler-1.0.0.jar -Dentity=user <csvPath|folderPath> <xsdPath> <outputDir>
```

When a directory is passed as `<csvPath>`, all CSV files in that folder are processed into a single XML output using multi-threaded execution.

### Stores (`-Dentity=store`)

Processes a pipe-separated DAT/TXT file with store location data.

```bash
java -jar target/pos-entity-compiler-1.0.0.jar -Dentity=store <datPath> <xsdPath> <outputDir>
```

### All entities (`-Dentity=all`)

Processes both users and stores in sequence (requires 5 arguments).

```bash
java -jar target/pos-entity-compiler-1.0.0.jar -Dentity=all <userCsv> <userXsd> <storeDat> <storeXsd> <outputDir>
```

### Examples

```bash
# Users: Single CSV file
java -jar target/pos-entity-compiler-1.0.0.jar -Dentity=user "examples/LayoutPOS/00000001 Vendedor/1550515287225.csv" "src/main/resources/schema/user-schema.xsd" "examples/output"

# Users: Batch folder mode
java -jar target/pos-entity-compiler-1.0.0.jar -Dentity=user "examples/batch" "src/main/resources/schema/user-schema.xsd" "examples/output"

# Stores: Location data
java -jar target/pos-entity-compiler-1.0.0.jar -Dentity=store "examples/tiendas/Centros.dat" "src/main/resources/schema/store-schema.xsd" "examples/output"
```

Output files are named with timestamp: `output_YYYYMMDD_HHMMSS.xml`

## Architecture

### Service Interfaces

| Interface | Responsibility |
|-----------|----------------|
| `CsvReader<I>` | Reads CSV files and scans folders for CSV files |
| `TxtReader<T>` | Reads pipe-separated TXT/DAT files |
| `UserMapper` | Maps `LayoutPOS` records to `UserXML` models |
| `StoreMapper` | Maps `LayoutTiendaDTO` records to `StoreXML` models |
| `UserIdGenerator` | Generates unique user IDs |
| `XmlMarshaller<T>` | Marshals batch objects to validated XML |
| `CsvConverter` | Orchestrates user conversion pipeline (single and batch) |
| `TXTtoXMLService` | Orchestrates store conversion pipeline |
| `BatchMapper<I, O>` | Generic mapper: `List<I> → O` batch object |
| `ProfileRoleService` | Maps POS template IDs to Enactor profile roles |
| `ScanFolder` | Scans directories for CSV files |

### Implementations

| Class | Interface |
|-------|-----------|
| `OpenCsvReader` | `CsvReader` |
| `TxtReaderBufferedImpl` | `TxtReader` |
| `LayoutPosUserMapper` | `UserMapper` |
| `LayoutStoreMapper` | `StoreMapper` |
| `RandomUserIdGenerator` | `UserIdGenerator` |
| `JaxbXmlMarshaller` | `XmlMarshaller` |
| `CSVtoXMLService` | `CsvConverter` |
| `TXTtoXMLServiceImpl` | `TXTtoXMLService` |
| `UserBatchMapper` | `BatchMapper<LayoutPOS, UserBatch>` |
| `StoreBatchMapper` | `BatchMapper<LayoutTiendaDTO, StoreBatch>` |
| `ProfileRoleServiceDictImpl` | `ProfileRoleService` |
| `ScanFolderImpl` | `ScanFolder` |
| `NamespacePrefixMapperImpl` | JAXB namespace prefix mapping |
| `StoreNamespaceDecorator` | Post-processing for store XML namespaces |

### Data Flow

```
Users (CSV → XML):
CSV File → OpenCsvReader → List<LayoutPOS>
                         ↓
                 LayoutPosUserMapper (per record)
                 ├── RandomUserIdGenerator → unique ID
                 ├── ProfileRoleServiceDictImpl → template key
                 └── DTO fields → UserXML properties
                         ↓
                  UserBatchMapper → UserBatch
                         ↓
                  JaxbXmlMarshaller → XSD Validation → XML Output

Stores (DAT → XML):
DAT File → TxtReaderBufferedImpl → List<LayoutTiendaDTO>
                         ↓
                  LayoutStoreMapper → List<StoreXML>
                         ↓
                  StoreBatchMapper → StoreBatch
                         ↓
                  JaxbXmlMarshaller → XSD Validation → XML Output
                         ↓
                  StoreNamespaceDecorator → Clean Batch + Inject Namespaces
```

### Namespace Prefix Control

JAXB's `NamespacePrefixMapper` (`org.glassfish.jaxb.runtime.marshaller`) ensures the `retail:` prefix is used for the `http://www.enactor.com/retail` namespace at marshalling time, eliminating the need for post-process regex prefix replacement.

## Project Structure

```
pos-entity-compiler/
├── pom.xml
├── src/main/
│   ├── java/org/poscompiler/
│   │   ├── Main.java                          # Entry point / entity selection
│   │   ├── constants/
│   │   │   └── Constants.java                 # Shared constants & defaults
│   │   ├── dto/
│   │   │   ├── LayoutPOS.java                 # CSV row DTO (15 fields)
│   │   │   └── LayoutTiendaDTO.java           # Store DAT row DTO (9 fields)
│   │   ├── model/                             # JAXB XML-bound models
│   │   │   ├── UserBatch.java                 # Root element <Batch> (users)
│   │   │   ├── UserXML.java                   # User entity
│   │   │   ├── UserNameXml.java               # Nested name structure
│   │   │   ├── AddressXML.java                # Nested address structure
│   │   │   ├── TimePeriodXML.java             # Weekly schedule periods
│   │   │   ├── UserRoleXML.java               # Role/region mapping (reserved)
│   │   │   ├── ProfileRole.java               # Template ID → profile mapping
│   │   │   ├── StoreBatch.java                # Root element <Batch> (stores)
│   │   │   ├── StoreXML.java                  # Store entity with LocationAddress & Safe
│   │   │   ├── LocalDateTimeAdapter.java      # JAXB date adapter
│   │   │   └── package-info.java              # XML namespace configuration
│   │   ├── service/
│   │   │   ├── CsvConverter.java              # User conversion orchestrator interface
│   │   │   ├── CsvReader.java                 # CSV reading interface
│   │   │   ├── TxtReader.java                 # TXT reading interface
│   │   │   ├── TXTtoXMLService.java           # Store conversion orchestrator interface
│   │   │   ├── UserMapper.java                # DTO → model mapping interface
│   │   │   ├── BatchMapper.java               # Generic List<I> → O mapper
│   │   │   ├── UserIdGenerator.java           # ID generation interface
│   │   │   ├── XmlMarshaller.java             # XML marshalling interface
│   │   │   ├── ProfileRoleService.java        # Profile lookup interface
│   │   │   ├── ScanFolder.java                # Directory scanning interface
│   │   │   └── impl/
│   │   │       ├── CSVtoXMLService.java               # User orchestration
│   │   │       ├── TXTtoXMLServiceImpl.java           # Store orchestration
│   │   │       ├── OpenCsvReader.java                 # CSV parser (multi-threaded)
│   │   │       ├── TxtReaderBufferedImpl.java         # TXT/DAT buffered reader
│   │   │       ├── LayoutPosUserMapper.java           # User DTO → XML
│   │   │       ├── LayoutStoreMapper.java             # Store DTO → XML
│   │   │       ├── UserBatchMapper.java               # User batch assembly
│   │   │       ├── StoreBatchMapper.java              # Store batch assembly
│   │   │       ├── RandomUserIdGenerator.java         # ID generation
│   │   │       ├── JaxbXmlMarshaller.java             # JAXB + XSD validation
│   │   │       ├── NamespacePrefixMapperImpl.java     # JAXB prefix control
│   │   │       ├── StoreNamespaceDecorator.java       # Store XML namespace injection
│   │   │       ├── ProfileRoleServiceDictImpl.java    # Dictionary-based lookup
│   │   │       └── ScanFolderImpl.java                # Directory scanning
│   │   └── factory/
│   │       ├── MarshallerFactory.java         # Creates JAXB marshallers
│   │       └── ReaderFactory.java             # Creates TXT readers
│   └── resources/
│       ├── config/
│       │   └── store-namespaces.properties    # Store namespace declarations
│       ├── data/
│       │   └── sample-user.xml                # Sample XML output
│       └── schema/
│           ├── user-schema.xsd                # User XML schema
│           ├── store-schema.xsd               # Store XML schema
│           └── profile-role-schema.xsd        # Profile role schema
└── examples/
    ├── LayoutPOS/                             # Input CSV files by role (10 roles)
    ├── batch/                                 # Batch CSV test files
    ├── tiendas/                               # Store location DAT files
    ├── created/                               # Manual test outputs
    ├── output/                                # Generated XML files
    ├── InboundExamples-xml/                   # Sample Enactor XML files
    ├── new-schema.xsd                         # Alternative schema (retail-focused)
    └── user-schema-typed.xsd                  # Extended user schema
```

## Dependencies

- **Java 21** - Source/Target
- **Jakarta XML Bind API** (4.0.0) - XML binding annotations
- **JAXB Implementation** (4.0.0) - XML processing + NamespacePrefixMapper
- **OpenCSV** (5.7.1) - CSV parsing
- **Lombok** (1.18.34) - Code generation
- **Maven Shade Plugin** (3.5.0) - Fat JAR packaging

## Supported POS Roles

| Template ID | Role | Enactor Profile |
|-------------|------|-----------------|
| 00000001 | Vendedor | SALES |
| 00000002 | Jefe Piso | SUPERVISOR |
| 00000003 | Jefe Administrativo | Por Definir |
| 00000004 | Recursos Humanos | Por Definir |
| 00000005 | Gerente | Por Definir |
| 00000006 | CAU | Por Definir |
| 00000007 | Soporte | Por Definir |
| 00000008 | Auditoria | Por Definir |
| 00000009 | Caja Auxiliar | Por Definir |
| 00000010 | Caja Principal | Por Definir |

# Guía de Importación y Validación de Usuarios

### 1. Importación del XML
Acceda al **Estate Manager** a través del siguiente enlace para cargar el archivo:
* **URL:** [Estate Manager](http://44.239.4.159/WebMaintenance/Layout/Standard/DesktopLayout.layout)
* **Acción:** Diríjase a **File Import** y cargue su archivo XML.

### 2. Verificación de Usuario
Antes de continuar, asegúrese de que el usuario se haya creado correctamente en el sistema:
* En el Estate Manager, vamos a la sección **Users**.
* Buscamos y confirmamos que el usuario definido en el XML aparece en la lista.

### 3. Sincronización en Data Broadcaster
Una vez verificado el usuario, debemos propagar los datos a las terminales:
1.  Vamos a **Data Broadcaster** y seleccionamos **User & Employees**.
2.  Configuramos en Predefined Broadcast lo siguiente: `Predefined Broadcast > New build All static data`.
3.  Ponemos en `Changes Since Date/Time` una fecha de un día anterior.
4.  Damos clic en submit
5.  Ahora en la pantalla Targets seleccionamos en Send To: `Send To > Regions`.
6.  Seleccionamos las regiones: **Mexico** y **United Kingdom**.
7.  Damos clic en submit
8.  **Nota:** Esperamos hasta que el estado muestre **2 / 6** para confirmar que el proceso terminó.

### 4. Prueba Final en Terminal (WebPos)
Para validar que el acceso funciona en el destino final:
* **URL:** [Terminal WebPos](http://44.239.4.159:39870/WebPos/HTMLPos/index.html)
* **ID de Terminal:** `0261-MPOS-AXL`
* **Acción:** En la pantalla de inicio, ingrese el **usuario y contraseña** que creamos en el XML.

Puede pasar que al hacer pruebas en la terminal POS no funcione, para solucionarlo basta con borrar las cookies del navegador y volver a intentarlo.

> **Resultado esperado:** Si logramos iniciar sesión, el proceso se considera exitoso.