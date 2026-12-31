# stats

The `stats` command generates statistics about the content of CityGML files, such as the number of city objects, the LoDs,
the extent and the appearance themes. The statistics are printed to the console and saved as a JSON report.

## Synopsis

```bash
citygml-tools stats [OPTIONS] <file>...
```

## Options

The [global options](../general-usage.md#global-options) are also available.

### Input options

| Option                        | Description                                                               | Default value |
|-------------------------------|---------------------------------------------------------------------------|---------------|
| `<file>...`                   | [Input files](../general-usage.md#input-files), folders or glob patterns. |               |
| `--input-encoding=<encoding>` | [Encoding](../general-usage.md#encoding) of input files.                  | From the file |

### Content options

| Option                     | Description                                                           | Default value |
|----------------------------|-----------------------------------------------------------------------|---------------|
| `-c`, `--compute-extent`   | [Compute the extent](#extent) from the geometries of the file.        |               |
| `-i`, `--id=<id>[,...]`    | Only count the city objects with these [IDs](#selected-city-objects). |               |
| `-t`, `--only-top-level`   | Only count top-level city objects.                                    |               |
| `-H`, `--object-hierarchy` | Show [how city objects are nested](#object-hierarchy).                |               |

### Report options

| Option                          | Description                                               | Default value |
|---------------------------------|-----------------------------------------------------------|---------------|
| `--[no-]json-report`            | Save a [JSON report](#json-reports) for each input file.  | `true`        |
| `-r`, `--summary-report=<file>` | Save a [JSON report](#json-reports) over all input files. |               |

### Schema options

| Option                           | Description                                                  | Default value |
|----------------------------------|--------------------------------------------------------------|---------------|
| `-s`, `--schema=<URI>[,...]`     | Files or URLs of additional [XML schemas](#missing-schemas). |               |
| `-f`, `--fail-on-missing-schema` | Fail if an [XML schema is missing](#missing-schemas).        |               |

## Usage

### Console output

The following command prints the statistics without saving a report:

```bash
citygml-tools stats city.gml --no-json-report
```

This is a shortened example of the output:

```text
=== CityGML content statistics ===
File: "/data/city.gml"
CityGML version: "2.0"
Reference systems: ["EPSG:25833"]
Extent: [390000.0,5819000.0,30.0,390060.0,5819010.0,42.0]
=== Geometry =====================
LoDs: [0,1,2]
hasImplicitGeometries: false
=== Appearance ===================
hasTextures: true
hasMaterials: false
hasGlobalAppearances: true
Themes: ["summer","winter"]
=== Object count =================
bldg:Building: 2
bldg:RoofSurface: 4
=== Generic attributes ===========
bldg:Building
    "owner" (StringAttribute)
```

If there are several input files, the output is a summary over all of them.

### JSON reports

The report of `city.gml` is saved as `city__statistics.json` in the same folder. Use `--summary-report` to also save the
summary over all input files:

```bash
citygml-tools stats data --summary-report=summary.json
```

!!! warning
    Existing reports are overwritten without asking.

The reports contain the same information as the console output. These are the most important properties:

| Property                                          | Content                                                              |
|---------------------------------------------------|----------------------------------------------------------------------|
| `file` or `files`                                 | The input files.                                                     |
| `version` or `versions`                           | CityGML versions.                                                    |
| `referenceSystems`                                | Names of the reference systems.                                      |
| `extent` or `extents`                             | Lower and upper corner, per reference system if there are several.   |
| `geometry`, `appearance`                          | LoDs, themes and other properties of the geometries and appearances. |
| `modules`, `ades`                                 | CityGML modules and ADEs with their namespaces.                      |
| `objectCount`, `geometryCount`, `appearanceCount` | Number of objects per type.                                          |
| `genericAttributes`                               | Names and types of the generic attributes per city object type.      |
| `hierarchies`                                     | Nested city objects, only with `--object-hierarchy`.                 |
| `missingSchemas`                                  | Namespaces without an XML schema.                                    |

### Extent

The extent is taken from the city model and only computed if it is missing there. If the extent in the file might be
wrong, compute it from the geometries:

```bash
citygml-tools stats city.gml --compute-extent
```

### Selected city objects

With `--id`, only the city objects with these IDs and their content are counted. Nested city objects such as building parts
can be selected as well. The extent is always computed for the selected city objects.

```bash
citygml-tools stats city.gml --id=ID_1,ID_2
```

The reference system of a nested city object is shown as `unknown` if it is only defined on its parent.

### Object hierarchy

`--object-hierarchy` adds an overview of the types that are nested in each other, with the number of city objects. It
cannot be combined with `--only-top-level`.

```bash
citygml-tools stats city.gml --object-hierarchy
```

```text
=== Aggregated hierarchies =======
|-- bldg:Building (2)
    |-- bldg:RoofSurface (4)
```

### Missing schemas

`stats` uses XML schemas to recognize the content of a file. The schemas of CityGML are included. For ADEs, the schema is
loaded from the location given in the file. If that is not possible, a warning is logged, the statistics can be incomplete,
and the [exit code](../general-usage.md#exit-codes) is `3`.

Use `--schema` to provide the missing schema. An extension for the ADE is not required.

```bash
citygml-tools stats city.gml --schema=my-ade.xsd
```

With `--fail-on-missing-schema`, the command stops with an error instead. The schemas of CityGML cannot be replaced.
