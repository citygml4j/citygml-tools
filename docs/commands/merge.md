# merge

The `merge` command combines several CityGML files into one file. Textures and other external files are copied to folders
next to the output file.

## Synopsis

```bash
citygml-tools merge [OPTIONS] --output=<file> <file>...
```

## Options

The [global options](../general-usage.md#global-options) are also available.

### Input and output options

| Option                              | Description                                                                  | Default value          |
|-------------------------------------|------------------------------------------------------------------------------|------------------------|
| `<file>...`                         | One or more [input files](#selecting-input-files), folders or glob patterns. |                        |
| `--input-encoding=<encoding>`       | [Encoding](../general-usage.md#encoding) of input files.                     | From the file          |
| `-o`, `--output=<file>`             | Name of the output file. Required.                                           |                        |
| `--output-encoding=<encoding>`      | Encoding to use for the output file.                                         | `UTF-8`                |
| `--[no-]pretty-print`               | Format and indent the output file.                                           | `true`                 |
| `-v`, `--citygml-version=<version>` | [CityGML version](#citygml-version) for output: `3.0`, `2.0`, `1.0`.         | Version of input files |

### Merge options

| Option                   | Description                                                                     | Default value |
|--------------------------|---------------------------------------------------------------------------------|---------------|
| `-c`, `--compute-extent` | [Compute the extent](#extent-and-reference-system) for input files without one. |               |
| `-i`, `--id-mode=<mode>` | [ID mode](#ids): `keep_all`, `keep_toplevel`, `replace_all`.                    | `keep_all`    |

### External file options

The [folders](#textures-and-other-external-files) are relative to the output file.

| Option                          | Description                                        | Default value                        |
|---------------------------------|----------------------------------------------------|--------------------------------------|
| `-t`, `--textures=<dir>`        | Folder for texture images.                         | `<output file name>_textures`        |
| `-l`, `--library-objects=<dir>` | Folder for library objects of implicit geometries. | `<output file name>_library_objects` |
| `-p`, `--point-files=<dir>`     | Folder for point cloud files.                      | `<output file name>_point_files`     |
| `-s`, `--timeseries=<dir>`      | Folder for timeseries files.                       | `<output file name>_timeseries`      |
| `-b`, `--buckets=<number>`      | Number of subfolders in each folder.               | `10`                                 |

## Usage

### Selecting input files

You can specify several files, folders and [glob patterns](../general-usage.md#input-files):

```bash
citygml-tools merge north.gml south.gml --output=city.gml
citygml-tools merge data --output=city.gml
```

A file that is found more than once is only merged once. If the output file already exists in an input folder, it is not
used as input. An existing output file is overwritten without asking.

### IDs

Duplicate IDs are not checked. If the input files use the same IDs, choose one of the modes that replace them:

| Mode            | Effect                                                                   |
|-----------------|--------------------------------------------------------------------------|
| `keep_all`      | All IDs are kept.                                                        |
| `keep_toplevel` | The IDs of top-level city objects are kept, and all others are replaced. |
| `replace_all`   | All IDs are replaced.                                                    |

New IDs are random and different in each run. References to the replaced IDs are updated.

```bash
citygml-tools merge data --output=city.gml --id-mode=keep_toplevel
```

### Extent and reference system

The extent of the output file covers all input files. It is only written if every input file contains a valid extent. Use
`--compute-extent` to compute it for the files without one:

```bash
citygml-tools merge data --output=city.gml --compute-extent
```

Coordinates are not transformed. If the input files use different reference systems, each city object keeps its own
reference system, and no extent is written for the entire file. Use [`reproject`](reproject.md) first to get a uniform
reference system.

### Textures and other external files

External files such as texture images are copied and renamed, so files with the same name do not overwrite each other. For
example, the images of `city.gml` are stored as `city_textures/1/tex_1.png`, `city_textures/2/tex_2.jpg` and so on. The
subfolders keep the folders small. Use `--buckets=0` to store the files without subfolders:

```bash
citygml-tools merge data --output=city.gml --textures=images --buckets=0
```

Files that already exist in a default folder are overwritten. In a folder that you specify yourself, they are kept, and the
new files get the next free numbers.

### CityGML version

The output file uses the CityGML version of the input files. If they have different versions, CityGML 3.0 is used, and a
warning is logged. Specify another version with `--citygml-version`:

```bash
citygml-tools merge data --output=city.gml --citygml-version=2.0
```

CityGML 3.0 does not support LoD4, so LoD4 geometries are skipped with a warning when converting to 3.0. Use the
[`upgrade`](upgrade.md) command for the input files first to keep them as LoD3.

## Examples

**Tiles with the same IDs**

Merge all tiles in the folder `data`. The IDs of nested objects and geometries are replaced because they are used in
several tiles, and the extent is also computed for tiles without one:

=== "Linux"

    ```bash
    citygml-tools merge data \
        --output=city.gml --id-mode=keep_toplevel --compute-extent
    ```

=== "Windows CMD"

    ```bat
    citygml-tools merge data ^
        --output=city.gml --id-mode=keep_toplevel --compute-extent
    ```

**Separate folders for buildings and trees**

Merge the files of two folders into a CityGML 2.0 file in a new folder, and store all images in its subfolder `appearance`:

=== "Linux"

    ```bash
    citygml-tools merge buildings trees \
        --output=merged/city.gml --textures=appearance --buckets=0 \
        --citygml-version=2.0
    ```

=== "Windows CMD"

    ```bat
    citygml-tools merge buildings trees ^
        --output=merged/city.gml --textures=appearance --buckets=0 ^
        --citygml-version=2.0
    ```

**Upgrading before merging**

Upgrade CityGML 2.0 files with LoD4 geometries to CityGML 3.0 first, and then merge the results:

```bash
citygml-tools upgrade data --use-lod4-as-lod3 --output=upgraded
citygml-tools merge upgraded --output=city.gml
```
