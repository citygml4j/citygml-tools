# apply-xslt

The `apply-xslt` command transforms city objects with your own XSLT stylesheets. Use it for changes that no other command
offers, for example to rename or remove attributes.

## Synopsis

```bash
citygml-tools apply-xslt [OPTIONS] --xsl-transform=<stylesheet>[,...] <file>...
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

### Transformation options

| Option                                     | Description                                                             | Default value |
|--------------------------------------------|-------------------------------------------------------------------------|---------------|
| `-x`, `--xsl-transform=<stylesheet>[,...]` | [Stylesheets](#writing-a-stylesheet) to apply, in this order. Required. |               |

## Usage

### Writing a stylesheet

Stylesheets can use XSLT and XPath up to version 3.0. The following stylesheet removes the generic attribute `owner` from
CityGML 2.0 files and copies everything else:

```xml title="remove-owner.xsl"
<xsl:stylesheet version="3.0"
    xmlns:xsl="http://www.w3.org/1999/XSL/Transform"
    xmlns:gen="http://www.opengis.net/citygml/generics/2.0">

  <xsl:template match="@*|node()">
    <xsl:copy>
      <xsl:apply-templates select="@*|node()"/>
    </xsl:copy>
  </xsl:template>

  <xsl:template match="gen:stringAttribute[@name='owner']"/>

</xsl:stylesheet>
```

```bash
citygml-tools apply-xslt city.gml --xsl-transform=remove-owner.xsl
```

The result is written to `city__transformed.gml`.

### Transformation of single objects

Each top-level city object is transformed on its own. This also works for very large files, but has some consequences for
the stylesheet:

- The top-level city object is the root element. Paths that start at the `CityModel` do not match.
- The stylesheet cannot access other top-level city objects.
- The stylesheet cannot change the `CityModel` element itself, for example its name or extent.

### Applying several stylesheets

The second stylesheet works on the result of the first one, and so on:

=== "Linux"

    ```bash
    citygml-tools apply-xslt city.gml \
        --xsl-transform=remove-owner.xsl,rename-attributes.xsl
    ```

=== "Windows CMD"

    ```bat
    citygml-tools apply-xslt city.gml ^
        --xsl-transform=remove-owner.xsl,rename-attributes.xsl
    ```

### Loading other files

Stylesheets can load other local files with `xsl:include`, `xsl:import` and `document()`. Loading files from the internet
is blocked.

### Messages

The output of `xsl:message` is written to the [log](../general-usage.md#logging).

### CityGML version

The output file uses the CityGML version of the input file unless you specify another version with `--citygml-version`.
CityGML 3.0 does not support LoD4, so LoD4 geometries are skipped with a warning when converting to 3.0. Use the
[`upgrade`](upgrade.md) command to keep them as LoD3.

The stylesheet is applied to the city objects in the version of the output file. For example, it must use the namespaces of
CityGML 3.0 with `--citygml-version=3.0`, even if the input file is CityGML 2.0.
