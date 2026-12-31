# Bundled OpenAPI schemas

Official JSON Schemas published by the OpenAPI Initiative, used by the golden tests to validate generated documents
without network access. Each file keeps the path of its source IRI below `https://spec.openapis.org/`.
They are unmodified downloads, the 3.0 and 3.1 files retrieved on 2026-11-26 and the 3.2 files on 2026-12-31.
Licence: Apache-2.0 (OpenAPI Initiative).

| File | Source IRI |
| --- | --- |
| `oas/3.0/schema/2024-10-18.json` | https://spec.openapis.org/oas/3.0/schema/2024-10-18 |
| `oas/3.1/schema-base/2026-11-05.json` | https://spec.openapis.org/oas/3.1/schema-base/2026-11-05 |
| `oas/3.1/schema/2026-11-05.json` | https://spec.openapis.org/oas/3.1/schema/2026-11-05 |
| `oas/3.1/dialect/2024-11-10.json` | https://spec.openapis.org/oas/3.1/dialect/2024-11-10 |
| `oas/3.1/meta/2024-11-10.json` | https://spec.openapis.org/oas/3.1/meta/2024-11-10 |
| `oas/3.2/schema-base/2025-11-23.json` | https://spec.openapis.org/oas/3.2/schema-base/2025-11-23 |
| `oas/3.2/schema/2025-11-23.json` | https://spec.openapis.org/oas/3.2/schema/2025-11-23 |
| `oas/3.2/dialect/2025-09-17.json` | https://spec.openapis.org/oas/3.2/dialect/2025-09-17 |
| `oas/3.2/meta/2025-09-17.json` | https://spec.openapis.org/oas/3.2/meta/2025-09-17 |

The set is closed: every `$ref` and `$schema` that is not a JSON Schema meta-schema (`json-schema.org`, shipped by the
validator) resolves to one of these files. The vocabulary identifiers `https://spec.openapis.org/oas/3.1/vocab/base`
and `https://spec.openapis.org/oas/3.2/vocab/base` are only names and have no document.

A 3.1 document is validated against `schema-base`, so its Schema Objects are checked against the OpenAPI 3.1 dialect,
when it declares no `jsonSchemaDialect`, the dated `.../dialect/2024-11-10`, or the undated `.../dialect/base` (which
`schema-base` does not accept, so the harness removes that field from a copy before validating). A document declaring
a `jsonSchemaDialect` from outside `https://spec.openapis.org/oas/` is validated against the generic `schema`, which
does not check Schema Objects. The validator evaluates everything offline; the vocabulary identifiers need no document.

3.2 works the same way, with the dated `.../3.2/dialect/2025-09-17` and the undated `.../3.2/dialect/base`. The
bundled revision is `schema-base/2025-11-23`, not the newest one, because it pins the dialect that http4k writes,
which `schema-base/2026-11-12` rejects. A document declaring an OpenAPI dialect that is not bundled for its version
fails, so that a new dialect cannot silently turn the Schema Object checks off.
