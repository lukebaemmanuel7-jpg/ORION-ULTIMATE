# json_repair tolerant parser core — selective intake

Upstream: `mangiucugna/json_repair`
Commit: `d4df60d653c3ce5e39046de3f8d350a87d4009e4`
License: MIT; original license is retained at `external/vendor/json_repair/LICENSE`.

Imported source modules (all copied byte-for-byte):
- `src/json_repair/json_parser.py` — blob `d99159e02f5487c0efe70cf6c09ef62ec11c9236`
- `src/json_repair/parse_array.py` — blob `00bafb578634d727f7cda730fdddb2d40ce1db63`
- `src/json_repair/parse_comment.py` — blob `58054a3371925df7ba3e664adfb660581eb2a533`
- `src/json_repair/parse_number.py` — blob `a5c36c05180f62fd32965a9db8ae6a46729e9b6e`
- `src/json_repair/parse_object.py` — blob `10676d1175c987ef50e32dd42acf9c5a91d7357f`
- `src/json_repair/parse_string.py` — blob `a92faa432879a59961f7a822241d564fb78702a8`
- `src/json_repair/parser_parenthesized.py` — blob `9ceb4bf34735094df9e2595779fbc67aec9a0fc7`
- `src/json_repair/parser_schema.py` — blob `d3197a31945aea6a3da08e4bb17ad0ad6fc1391b`
- `src/json_repair/parse_string_helpers/object_key_context.py` — blob `e21168b3955801ce922ecdcef895038c05be12d4`
- `src/json_repair/parse_string_helpers/object_value_context.py` — blob `312b1c8ff1655cb3fcd7bf4706dfd306dcf6fe20`
- `src/json_repair/parse_string_helpers/parse_boolean_or_null.py` — blob `548a24c70f7dc9fe140096548607196d78183645`
- `src/json_repair/parse_string_helpers/parse_json_llm_block.py` — blob `66b2790b6e91915f6ddf56649c2c0601f2ad7fa0`
- `src/json_repair/utils/json_context.py` — blob `2fbed3dfb759ed31fac1a055d7cd7f6df747b71f`
- `src/json_repair/utils/constants.py` — blob `392ee47bdd4e6b6a0dc5b6be71aa0894216862bc`
- `src/json_repair/utils/object_comparer.py` — blob `b7f76177d9a8da2601ab86c1dd709d166b972ef8`
- `src/json_repair/utils/pattern_properties.py` — blob `545d2ebebb7767ef553750faa4e26d4138b700df`

The parser-core dependency closure includes the previously imported `utils/string_file_wrapper.py`. Three empty `__init__.py` files were added locally to make package boundaries explicit; these are intake glue, not upstream files.

## Deliberate exclusions

The upstream public wrapper `json_repair.py` and `schema_repair.py` were not copied. They add file/CLI and schema-model behavior, including dynamic module loading for caller-selected schema models. Upstream tests were not copied because the selected parser tests depend on the excluded wrapper API and broader fixtures. No tests have been executed.

## Safety and correctness cautions

The parser is heuristic and can transform malformed input. Treat its output as untrusted data. Validate it against ORION-owned schemas and policies before using it for commands, permissions, memory writes, or other consequential operations. Successful parsing does not prove that the original input was accurate or safe.

No external runtime dependencies were found in the imported parser-core modules. Syntax, compatibility, performance, tests and runtime integration have not been performed. The code remains isolated and is not wired into ORION CORE.
