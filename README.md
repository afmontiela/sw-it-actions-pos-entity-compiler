# POS Entity Compiler

A Java project that converts POS Layout CSV files into XML Enactor format.

## Overview

This compiler reads CSV files containing POS (Point of Sale) user layout data and transforms them into validated XML files using an XSD schema. It's designed to process user batch data from various POS roles (Vendedor, Jefe Piso, Gerente, etc.). The schema is based on Enactor format.

Supports both single file and batch folder processing with multi-threaded execution.

## Features

- **CSV to XML Conversion**: Transforms CSV user data into structured XML
- **Batch Processing**: Process entire folders of CSV files automatically
- **XSD Validation**: Validates output XML against a user schema
- **JAXB Marshalling**: Uses Jakarta XML Bind for XML generation
- **OpenCSV Integration**: Reliable CSV parsing with multi-threaded processing
- **SOLID Architecture**: Interface-driven design with dependency injection
- **Profile Role Mapping**: Maps 10 POS template IDs to Enactor profile roles

## Requirements

- Java 21+
- Maven 3.8+

## Build

```bash
mvn clean package
```

Generates a fat JAR with all dependencies at `target/pos-entity-compiler-1.0.0.jar`.

## Run

### Single CSV File

```bash
java -jar target/pos-entity-compiler-1.0.0.jar <csvPath> <xsdPath> <outputDir>
```

### Batch Folder Processing

```bash
java -jar target/pos-entity-compiler-1.0.0.jar <folderPath> <xsdPath> <outputDir>
```

When a directory is passed, all CSV files in that folder are processed into a single XML output using multi-threaded execution.

### Examples

```bash
# Process single CSV
java -jar target/pos-entity-compiler-1.0.0.jar "examples/LayoutPOS/00000001 Vendedor/1550515287225.csv" "src/main/resources/schema/user-schema.xsd" "examples/output"

# Process entire role folder (batch mode)
java -jar target/pos-entity-compiler-1.0.0.jar "examples/LayoutPOS/00000001 Vendedor" "src/main/resources/schema/user-schema.xsd" "examples/output"
```

Output files are named with timestamp: `output_YYYYMMDD_HHMMSS.xml`

## Architecture

### Service Interfaces

| Interface | Responsibility |
|-----------|----------------|
| `CsvReader` | Reads CSV files and scans folders for CSV files |
| `UserMapper` | Maps `LayoutPOS` records to `UserXML` models |
| `UserIdGenerator` | Generates unique user IDs |
| `XmlMarshaller` | Marshals `UserBatch` to validated XML |
| `CsvConverter` | Orchestrates the full conversion pipeline (single and batch) |
| `ProfileRoleService` | Maps POS template IDs to Enactor profile roles |
| `ScanFolder` | Scans directories for CSV files |

### Implementations

| Class | Interface |
|-------|-----------|
| `OpenCsvReader` | `CsvReader` |
| `LayoutPosUserMapper` | `UserMapper` |
| `RandomUserIdGenerator` | `UserIdGenerator` |
| `JaxbXmlMarshaller` | `XmlMarshaller` |
| `CSVtoXMLService` | `CsvConverter` |
| `ProfileRoleServiceDictImpl` | `ProfileRoleService` |
| `ScanFolderImpl` | `ScanFolder` |

### Data Flow

```
Single File:
CSV File → CsvReader → List<LayoutPOS>
                       ↓
               UserMapper (per record)
               ├── UserIdGenerator → unique ID
               ├── ProfileRoleService → template key
               └── DTO fields → UserXML properties
                       ↓
                List<UserXML> → UserBatch
                       ↓
                XmlMarshaller → XSD Validation → XML Output

Batch Folder:
Folder Path → ScanFolder → List<CSV paths>
                       ↓
               Thread Pool (per CSV)
               ├── CsvReader → List<LayoutPOS>
               └── UserMapper → List<UserXML>
                       ↓
                Combined List<UserXML> → UserBatch
                       ↓
                XmlMarshaller → XSD Validation → XML Output
```

## Project Structure

```
pos-entity-compiler/
├── pom.xml
├── src/main/
│   ├── java/org/poscompiler/
│   │   ├── Main.java                      # Entry point / composition root
│   │   ├── constants/
│   │   │   └── Constants.java             # Shared constants & defaults
│   │   ├── dto/
│   │   │   └── LayoutPOS.java             # CSV row DTO (15 fields)
│   │   ├── model/                         # JAXB XML-bound models
│   │   │   ├── UserBatch.java             # Root element (<retail:Batch>)
│   │   │   ├── UserXML.java               # User entity
│   │   │   ├── UserNameXml.java           # Nested name structure
│   │   │   ├── AddressXML.java            # Nested address structure
│   │   │   ├── TimePeriodXML.java         # Weekly schedule periods
│   │   │   ├── UserRoleXML.java           # Role/region mapping (reserved)
│   │   │   ├── ProfileRole.java           # Template ID → profile mapping
│   │   │   ├── LocalDateTimeAdapter.java  # JAXB date adapter
│   │   │   └── package-info.java          # XML namespace configuration
│   │   └── service/
│   │       ├── CsvConverter.java          # Conversion orchestrator interface
│   │       ├── CsvReader.java             # CSV reading interface
│   │       ├── UserMapper.java            # DTO → model mapping interface
│   │       ├── UserIdGenerator.java       # ID generation interface
│   │       ├── XmlMarshaller.java         # XML marshalling interface
│   │       ├── ProfileRoleService.java    # Profile lookup interface
│   │       ├── ScanFolder.java            # Directory scanning interface
│   │       └── impl/
│   │           ├── CSVtoXMLService.java           # Orchestration
│   │           ├── OpenCsvReader.java             # CSV parsing (multi-threaded)
│   │           ├── LayoutPosUserMapper.java       # DTO → XML mapping
│   │           ├── RandomUserIdGenerator.java     # ID generation
│   │           ├── JaxbXmlMarshaller.java         # JAXB + XSD validation
│   │           ├── ProfileRoleServiceDictImpl.java# Dictionary-based lookup
│   │           └── ScanFolderImpl.java            # Directory scanning
│   └── resources/
│       ├── data/
│       │   └── sample-user.xml            # Sample XML output
│       └── schema/
│           ├── user-schema.xsd            # Main XML schema
│           └── profile-role-schema.xsd    # Profile role schema
└── examples/
    ├── LayoutPOS/                         # Input CSV files by role (10 roles)
    ├── batch/                             # Batch CSV test files
    ├── created/                           # Manual test outputs
    ├── output/                            # Generated XML files
    ├── InboundExamples-xml/               # Sample Enactor XML files
    ├── new-schema.xsd                     # Alternative schema (retail-focused)
    └── user-schema-typed.xsd              # Extended user schema
```

## Dependencies

- **Java 21** - Source/Target
- **Jakarta XML Bind API** (4.0.0) - XML binding annotations
- **JAXB Implementation** (4.0.0) - XML processing runtime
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
4.  Seleccionamos las regiones: **Mexico** y **United Kingdom**.
5.  Damos clic en submit
5.  **Nota:** Esperamos hasta que el estado muestre **2 / 6** para confirmar que el proceso terminó.

### 4. Prueba Final en Terminal (WebPos)
Para validar que el acceso funciona en el destino final:
* **URL:** [Terminal WebPos](http://44.239.4.159:39870/WebPos/HTMLPos/index.html)
* **ID de Terminal:** `0261-MPOS-AXL`
* **Acción:** En la pantalla de inicio, ingrese el **usuario y contraseña** que creamos en el XML.

Puede pasar que al hacer pruebas en la terminal POS no funcione, para solucionarlo basta con borrar las cookies del 
navegador y volver a intentarlo.

> **Resultado esperado:** Si logramos iniciar sesión, el proceso se considera exitoso.