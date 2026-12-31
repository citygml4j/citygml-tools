# validate

The `validate` command checks CityGML files against the CityGML XML schemas. It finds, for example, unknown elements,
missing mandatory elements and invalid values. It does not check the geometries, for example whether a solid is closed.

## Synopsis

```bash
citygml-tools validate [OPTIONS] <file>...
```

## Options

The [global options](../general-usage.md#global-options) are also available.

| Option                        | Description                                                               | Default value |
|-------------------------------|---------------------------------------------------------------------------|---------------|
| `<file>...`                   | [Input files](../general-usage.md#input-files), folders or glob patterns. |               |
| `--input-encoding=<encoding>` | [Encoding](../general-usage.md#encoding) of input files.                  | From the file |
| `-e`, `--suppress-errors`     | Do not print the [validation errors](#validation-errors).                 |               |
| `-s`, `--schema=<URI>[,...]`  | Files or URLs of additional [XML schemas](#schemas-of-ades).              |               |

## Usage

### Validation errors

Each validation error is printed with its line and column in the input file:

```bash
citygml-tools validate city.gml
```

```text
[10:15:21 ERROR] Invalid content at [27, 23]: cvc-complex-type.2.4.a: Invalid content was found starting with element ...
[10:15:21 WARN] The file is invalid. Found 1 error(s).
[10:15:21 WARN] Validation complete. Found 1 invalid file(s).
```

The language of these errors depends on your system.

### Validating many files

All files are validated, even if some of them are invalid. Files that are not well-formed XML count as invalid. Use
`--suppress-errors` to only see which files are invalid:

```bash
citygml-tools validate data --suppress-errors
```

Files that use a DTD or entities stored outside the file are also reported as invalid because these are not loaded for
security reasons.

### Exit code for scripts

The [exit code](../general-usage.md#exit-codes) is `0` if all files are valid and `3` if at least one file is invalid:

=== "Linux"

    ```bash
    citygml-tools validate city.gml && echo "valid"
    ```

=== "Windows CMD"

    ```bat
    citygml-tools validate city.gml && echo valid
    ```

### Schemas of ADEs

The schemas of CityGML are included and cannot be replaced. The schemas of ADEs are loaded from the locations given at the
root element of the file (`xsi:schemaLocation`). A warning is logged if that fails. Use `--schema` if the location is
missing or wrong:

```bash
citygml-tools validate city.gml --schema=my-ade.xsd
```
