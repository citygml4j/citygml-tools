# citygml-tools

citygml-tools is a command line utility that bundles several operations for processing
[CityGML](https://www.ogc.org/standards/citygml) files. It supports CityGML 3.0, 2.0 and 1.0, and converts from and to
[CityJSON](https://www.cityjson.org/) 2.0, 1.1 and 1.0.

New to citygml-tools? [Getting started](getting-started.md) shows how to install the program and run the first command.
[General usage](general-usage.md) explains what the commands have in common, such as selecting input files and controlling
where the output is written.

## Commands

| Command                                      | Description                                                  |
|----------------------------------------------|--------------------------------------------------------------|
| [`stats`](commands/stats.md)                 | Generate statistics about the content of CityGML files.      |
| [`validate`](commands/validate.md)           | Validate CityGML files against the CityGML XML schemas.      |
| [`apply-xslt`](commands/apply-xslt.md)       | Transform city objects based on XSLT stylesheets.            |
| [`change-height`](commands/change-height.md) | Change the height values of city objects by a given offset.  |
| [`remove-apps`](commands/remove-apps.md)     | Remove appearances from city objects.                        |
| [`to-local-apps`](commands/to-local-apps.md) | Convert global appearances into local ones.                  |
| [`clip-textures`](commands/clip-textures.md) | Clip texture images to the extent of the target surface.     |
| [`merge`](commands/merge.md)                 | Merge multiple CityGML files into a single file.             |
| [`subset`](commands/subset.md)               | Create subsets of top-level city objects.                    |
| [`filter-lods`](commands/filter-lods.md)     | Filter LoD representations of city objects.                  |
| [`reproject`](commands/reproject.md)         | Reproject city objects to a new coordinate reference system. |
| [`from-cityjson`](commands/from-cityjson.md) | Convert CityJSON files into CityGML format.                  |
| [`to-cityjson`](commands/to-cityjson.md)     | Convert CityGML files into CityJSON format.                  |
| [`upgrade`](commands/upgrade.md)             | Upgrade CityGML files to version 3.0.                        |

## License and contact

citygml-tools is developed by Claus Nagel and licensed under the
[Apache License, Version 2.0](https://www.apache.org/licenses/LICENSE-2.0). Please report bugs and suggest features as
[GitHub issues](https://github.com/citygml4j/citygml-tools/issues).
