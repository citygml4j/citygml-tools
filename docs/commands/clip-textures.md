# clip-textures

The `clip-textures` command cuts out the part of a texture image that is used by a surface, and stores it as a new image.
This is useful if large images such as aerial photos or texture atlases are shared by many surfaces, but only a small part
of the city objects is needed, for example after creating a [subset](subset.md).

## Synopsis

```bash
citygml-tools clip-textures [OPTIONS] <file>...
```

## Options

The [global options](../general-usage.md#global-options) are also available.

### Input and output options

| Option                              | Description                                                               | Default value         |
|-------------------------------------|---------------------------------------------------------------------------|-----------------------|
| `<file>...`                         | [Input files](../general-usage.md#input-files), folders or glob patterns. |                       |
| `--input-encoding=<encoding>`       | [Encoding](../general-usage.md#encoding) of input files.                  | From the file         |
| `-o`, `--output=<dir>`              | Store [output files](../general-usage.md#output-files) in this directory. | Folder of input file  |
| `--output-encoding=<encoding>`      | Encoding to use for output files.                                         | `UTF-8`               |
| `--[no-]pretty-print`               | Format and indent output files.                                           | `true`                |
| `-O`, `--overwrite`                 | [Overwrite input files](../general-usage.md#overwriting-input-files).     |                       |
| `-v`, `--citygml-version=<version>` | [CityGML version](#citygml-version) for output: `3.0`, `2.0`, `1.0`.      | Version of input file |

### Image options

| Option                                    | Description                                                          | Default value      |
|-------------------------------------------|----------------------------------------------------------------------|--------------------|
| `-j`, `--force-jpeg`                      | Store all images as JPEG. See [image formats](#image-formats).       |                    |
| `-q`, `--jpeg-compression-quality=<0..1>` | Quality of JPEG images.                                              | `1.0`              |
| `-t`, `--textures=<dir>`                  | [Folder](#image-folder) for the images, relative to the output file. | `clipped_textures` |
| `-b`, `--texture-buckets=<number>`        | Number of [subfolders](#image-folder) in the image folder.           | `10`               |

### Texture coordinate options

| Option                                | Description                                                            | Default value |
|---------------------------------------|------------------------------------------------------------------------|---------------|
| `-c`, `--clamp-texture-coordinates`   | Limit [texture coordinates](#texture-coordinates) to the range 0 to 1. |               |
| `--texture-vertex-precision=<digits>` | Decimal places of the texture coordinates.                             | `7`           |

## Usage

### Clipping images

```bash
citygml-tools clip-textures city.gml --output=clipped
```

The images are stored in `clipped/clipped_textures`, and the texture coordinates are adapted. The original images are never
changed or deleted.

Some images cannot be clipped. They are copied or keep their location like the images of
[other commands](../general-usage.md#textures-and-other-external-files). This affects georeferenced textures, textures
without texture coordinates, textures that are used by several appearances through a reference, and images that cannot be
read, such as CMYK images. Missing images are reported with a warning.

### Image formats

JPEG and TIFF images keep their format. PNG, GIF and BMP images are stored as PNG. Use `--force-jpeg` to store all images as
JPEG, and `--jpeg-compression-quality` to make the files smaller:

```bash
citygml-tools clip-textures city.gml --force-jpeg --jpeg-compression-quality=0.8
```

JPEG does not support transparency. Transparent pixels become white, which is reported with a warning.

### Image folder

The images are called `tex_1`, `tex_2` and so on, and are distributed over numbered subfolders, for example
`clipped_textures/1/tex_1.png`. This keeps the folders small. The following command uses another folder without subfolders:

```bash
citygml-tools clip-textures city.gml --textures=images --texture-buckets=0
```

Images that already exist in the folder are not overwritten. The new images get the next free numbers.

### Texture coordinates

Texture coordinates outside the range 0 to 1 repeat the image. Such images are not clipped, and a warning tells you how
many surfaces are affected. If this is not intended, for example because of rounding errors in the input file, use
`--clamp-texture-coordinates` to limit them to this range.

```bash
citygml-tools clip-textures city.gml --clamp-texture-coordinates
```

### CityGML version

The output file uses the CityGML version of the input file unless you specify another version with `--citygml-version`.
CityGML 3.0 does not support LoD4, so LoD4 geometries are skipped with a warning when converting to 3.0. Use the
[`upgrade`](upgrade.md) command to keep them as LoD3.
