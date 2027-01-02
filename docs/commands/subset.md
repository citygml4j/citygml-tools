# subset

The `subset` command extracts top-level city objects from CityGML files, for example all buildings in a given area. The
city objects can be selected by type, ID and bounding box. Several subsets can be created in one run.

## Synopsis

```bash
citygml-tools subset [OPTIONS] [FILTER_OPTIONS] <file>...
citygml-tools subset [OPTIONS] <file>... group [FILTER_OPTIONS] ...
```

The first form creates one subset, the second form creates [one subset per `group`](#creating-multiple-subsets).

## Options

The [global options](../general-usage.md#global-options) are also available.

### Input and output options

| Option                              | Description                                                               | Default value         |
|-------------------------------------|---------------------------------------------------------------------------|-----------------------|
| `<file>...`                         | [Input files](../general-usage.md#input-files), folders or glob patterns. |                       |
| `--input-encoding=<encoding>`       | [Encoding](../general-usage.md#encoding) of input files.                  | From the file         |
| `-d`, `--duplicate-mode=<mode>`     | [Duplicate mode](#creating-multiple-subsets): `allow`, `first`.           | `allow`               |
| `-o`, `--output=<dir>`              | Store [output files](../general-usage.md#output-files) in this directory. | Folder of input file  |
| `--output-encoding=<encoding>`      | Encoding to use for output files.                                         | `UTF-8`               |
| `--[no-]pretty-print`               | Format and indent output files.                                           | `true`                |
| `-O`, `--overwrite`                 | [Overwrite input files](../general-usage.md#overwriting-input-files).     |                       |
| `-v`, `--citygml-version=<version>` | [CityGML version](#citygml-version) for output: `3.0`, `2.0`, `1.0`.      | Version of input file |

### Filter options

| Option                                    | Description                                                                     | Default value |
|-------------------------------------------|---------------------------------------------------------------------------------|---------------|
| `-t`, `--type-name=<[prefix:]name>[,...]` | [Types](#filtering-by-type) of the top-level city objects.                      |               |
| `--namespace=<prefix=name>[,...]`         | Prefix-to-namespace mappings for `--type-name`.                                 |               |
| `-i`, `--id=<id>[,...]`                   | IDs (`gml:id`) of the top-level city objects.                                   |               |
| `-b`, `--bbox=<minx,miny,maxx,maxy>`      | [Bounding box](#filtering-by-bounding-box) in the reference system of the file. |               |
| `--bbox-mode=<mode>`                      | Bounding box mode: `intersects`, `within`.                                      | `intersects`  |
| `--invert`                                | [Invert](#combining-filters) the filter result.                                 |               |
| `-l`, `--limit=<limit>`                   | [Maximum number](#limiting-the-number-of-objects) of top-level city objects.    |               |
| `--start-index=<index>`                   | Index of the first matching city object to use, starting at 0.                  | `0`           |
| `--[no-]remove-group-members`             | Remove non-matching members from [city object groups](#city-object-groups).     | `true`        |

### Group options

A `group` takes all filter options, and the following option:

| Option                | Description                     | Default value                     |
|-----------------------|---------------------------------|-----------------------------------|
| `-n`, `--name=<name>` | Suffix of the output file name. | Index of the group, starting at 1 |

## Usage

### Combining filters

A city object must satisfy all given filters. `--invert` applies to the combined result of `--type-name`, `--id` and
`--bbox`. For example, `--type-name=Building --id=ID_1 --invert` keeps everything except the building `ID_1`.

The following command removes two city objects from the input file:

```bash
citygml-tools subset city.gml --id=ID_1,ID_2 --invert --overwrite
```

If no city object matches, the output file is still written, but contains no city objects. This is only logged as
information, and the exit code is `0`.

### Filtering by type

Use the names of the CityGML types, such as `Building`, `Road` or `SolitaryVegetationObject`. Names are case-sensitive,
and an unknown name is an error. The filter only checks top-level city objects, so `BuildingPart` finds nothing.

```bash
citygml-tools subset city.gml --type-name=Building,Bridge
```

The usual CityGML prefixes such as `bldg` are predefined, but are not required. For types of an ADE, load the
[extension](../general-usage.md#extensions) and define a prefix with `--namespace`:

=== "Linux"

    ```bash
    citygml-tools subset city.gml \
        --type-name=my:Shelter --namespace=my=http://www.example.com/my-ade
    ```

=== "Windows CMD"

    ```bat
    citygml-tools subset city.gml ^
        --type-name=my:Shelter --namespace=my=http://www.example.com/my-ade
    ```

### Filtering by bounding box

The coordinates must use the reference system and axis order of the input file. They are not transformed. Heights are
ignored.

With `intersects`, the extent of a city object must overlap or touch the bounding box. With `within`, it must be
completely inside. Only the extent is compared, not the exact shape of the city object.

```bash
citygml-tools subset city.gml --bbox=3500,5800,3600,5900 --bbox-mode=within
```

City objects that use more than one reference system cannot be checked. They are reported as errors and treated as not
matching.

### Limiting the number of objects

`--limit` and `--start-index` are applied after all other filters, separately for each input file. The following command
extracts the buildings 101 to 200:

```bash
citygml-tools subset city.gml --type-name=Building --start-index=100 --limit=100
```

[City object groups](#city-object-groups) are counted after all other city objects.

### Creating multiple subsets

Each `group` creates a separate output file with its own filters. This avoids running the command several times on the
same input file.

=== "Linux"

    ```bash
    citygml-tools subset city.gml \
        group --name=buildings --type-name=Building \
        group --name=roads --type-name=Road
    ```

=== "Windows CMD"

    ```bat
    citygml-tools subset city.gml ^
        group --name=buildings --type-name=Building ^
        group --name=roads --type-name=Road
    ```

This creates the files `city__subset_buildings.gml` and `city__subset_roads.gml`, or `city_buildings.gml` and
`city_roads.gml` with `--output`.

- Input and output options must be specified before the first `group`.
- Filter options must be specified after a `group`. They are not allowed on `subset` itself.
- Names must be unique, ignoring case.
- `--overwrite` can only be used with a single `group`.

By default, a city object is written to every subset it matches. With `--duplicate-mode=first`, it is only written to the
first one. A final `group` without filters then collects all remaining city objects:

```bash
citygml-tools subset city.gml -d first group -n buildings -t Building group -n rest
```

### City object groups

This section is about the CityGML type `CityObjectGroup`, not about the `group` of the command line.

City object groups are filtered like other city objects. With `--bbox`, a group is also kept if at least one of its
members is kept. References to members that are not part of the subset are removed, and a group without any remaining
members is dropped. To extract only the groups, keep the references with `--no-remove-group-members`:

```bash
citygml-tools subset city.gml --type-name=CityObjectGroup --no-remove-group-members
```

### Appearances

Global appearances are reduced to the surfaces of the subset. Local appearances stay with their city object.

### Shared geometries

A city object can refer to a geometry of another top-level city object. If the other object is not part of the subset, the
reference cannot be resolved in the output file. The command logs a warning with the number of these geometries, and their
IDs with `--log-level=debug`.

### CityGML version

The output file uses the CityGML version of the input file unless you specify another version with `--citygml-version`.
CityGML 3.0 does not support LoD4, so LoD4 geometries are skipped with a warning when converting to 3.0. Use the
[`upgrade`](upgrade.md) command to keep them as LoD3.

## Examples

**Buildings of an area from several files**

Extract all buildings that are completely inside an area from the files in the folder `data`, and store them as CityGML 2.0
in the folder `center`:

=== "Linux"

    ```bash
    citygml-tools subset data \
        --type-name=Building --bbox=3500,5800,3600,5900 --bbox-mode=within \
        --citygml-version=2.0 --output=center
    ```

=== "Windows CMD"

    ```bat
    citygml-tools subset data ^
        --type-name=Building --bbox=3500,5800,3600,5900 --bbox-mode=within ^
        --citygml-version=2.0 --output=center
    ```

**Adjacent areas without duplicates**

Split a file into two adjacent areas. City objects on the common border are only written to the first one:

=== "Linux"

    ```bash
    citygml-tools subset city.gml --duplicate-mode=first \
        group --name=west --bbox=3500,5800,3600,5900 \
        group --name=east --bbox=3600,5800,3700,5900
    ```

=== "Windows CMD"

    ```bat
    citygml-tools subset city.gml --duplicate-mode=first ^
        group --name=west --bbox=3500,5800,3600,5900 ^
        group --name=east --bbox=3600,5800,3700,5900
    ```

**Small test file without vegetation**

Write the first 1000 city objects that are not vegetation to the folder `sample`:

=== "Linux"

    ```bash
    citygml-tools subset city.gml \
        --type-name=SolitaryVegetationObject,PlantCover --invert --limit=1000 \
        --output=sample
    ```

=== "Windows CMD"

    ```bat
    citygml-tools subset city.gml ^
        --type-name=SolitaryVegetationObject,PlantCover --invert --limit=1000 ^
        --output=sample
    ```
