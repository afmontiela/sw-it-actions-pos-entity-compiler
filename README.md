# POS Entity Compiler

A Java project that converts POS Layout CSV files into XML Enactor format.

## Overview

This compiler reads CSV files containing POS (Point of Sale) user layout data and transforms them into validated XML files using an XSD schema. It's designed to process user batch data from various POS roles (Vendedor, Jefe Piso, Gerente, etc.). The schema is based on Enactor format.

## Features

- **CSV to XML Conversion**: Transforms CSV user data into structured XML
- **XSD Validation**: Validates output XML against a user schema
- **JAXB Marshalling**: Uses Jakarta XML Bind for XML generation
- **OpenCSV Integration**: Reliable CSV parsing

## Requirements

- Java 21+
- Maven 3.8+

## Build

```bash
mvn clean package
```

## Run

```bash
java -jar pos-compiler.jar <csvPath> <xsdPath> <outputDir>
```

### Example
```bash
java -jar target/pos-entity-compiler-1.0.0.jar "examples/LayoutPOS/00000001 Vendedor/1550515287225.csv" "src/main/resources/schema/user-schema.xsd" "examples/output"
```

## How It Works

### Architecture

| Component | Description |
|-----------|-------------|
| `Main.java` | Entry point that invokes the converter |
| `CSVtoXMLService` | Core service that reads CSV and produces XML |
| `LayoutPOS` | DTO model representing CSV row data |
| `UserXML` | JAXB model for XML output structure |
| `user-schema.xsd` | XSD schema for XML validation |

### Data Flow

```
CSV File → CSVtoXMLService → JAXB Marshaller → XSD Validation → XML Output
```

1. **Input**: CSV files
2. **Processing**: 
   - Reads CSV skipping header row
   - Maps each row to `UserXML` model
   - Sets userId, password, location, name, address, and role
3. **Output**: Validated XML

### Sample CSV Structure

```csv
USER_ID,APPLICATION_PASSWORD,STORE,USER_NAME,...
10001,pass123,001,Juan Perez,...
```

### Output XML Structure

```xml
<?xml version="1.0" encoding="UTF-8"?>
<userBatch>
    <users>
        <userId>10001</userId>
        <password>pass123</password>
        <locationId>001</locationId>
        <userName>
            <surname>Juan Perez</surname>
        </userName>
        ...
    </users>
</userBatch>
```

## Project Structure

```
pos-entity-compiler/
├── pom.xml                    # Maven configuration
├── src/main/
│   ├── java/org/poscompiler/
│   │   ├── Main.java          # Entry point
│   │   ├── model/             # Data models (UserXML, LayoutPOS, etc.)
│   │   └── service/           # CSV conversion services
│   └── resources/
│       └── schema/
│           └── user-schema.xsd # XML schema
└── target/                   
```

## Dependencies

- **Jakarta XML Bind** (4.0.0) - XML processing
- **OpenCSV** (5.7.1) - CSV parsing
- **Lombok** (1.18.34) - Code generation