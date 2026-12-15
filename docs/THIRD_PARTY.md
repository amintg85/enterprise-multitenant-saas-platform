# Third-party software

Nimbus is released under the [MIT License](../LICENSE). Third-party components keep their own licenses. This review was done on December 15, 2026 and found no conflict with publishing the source under MIT.

## Included in this repository

| Component | License | Notice |
| --- | --- | --- |
| UI components in `frontend/src/components/ui`, based on shadcn/ui | MIT, Copyright (c) 2023 shadcn | [License text](../frontend/public/licenses/shadcn-ui.txt) |

The favicon was drawn for this project. Screenshots show this application with fictional data.

## Web console dependencies

Nearly all production packages use MIT, ISC, Apache-2.0, BSD, 0BSD or BlueOak licenses. No GPL, LGPL or AGPL license was reported. These three differ:

| Package | License | Use |
| --- | --- | --- |
| `@fontsource-variable/geist` | OFL-1.1 | Font files in the built web app, which serves the [license text](../frontend/public/licenses/geist-font.txt) at `/licenses/geist-font.txt` |
| `lightningcss` | MPL-2.0 | Build tool, unmodified |
| `caniuse-lite` | CC-BY-4.0 | Browser support data for build tooling |

## API dependencies

The packaged JAR contains 129 libraries. Most use Apache-2.0; the rest use MIT, MIT-0, BSD, CC0, EDL-1.0 or the licenses below.

| Library | License | Note |
| --- | --- | --- |
| Logback | EPL-2.0 or LGPL-2.1 | Used unmodified as a library |
| AspectJ weaver | EPL-2.0 | Used unmodified as a library |
| Jakarta Annotations and Transactions | EPL-2.0 or GPL-2.0 with Classpath Exception | Used unmodified as libraries |
| Jakarta Mail, Angus Mail, Jakarta Persistence | EDL-1.0 is one of the offered licenses | Permissive option |

## Container images

The repository contains Dockerfiles, not images. Built images include Alpine Linux packages such as BusyBox and GnuPG under GPL and LGPL licenses. These do not affect the license of this source code, but anyone who distributes built images must meet the terms of those packages, including access to source where required.
