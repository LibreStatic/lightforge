# Vendored sources (provenance)

Decode-only subset of libjxl, copied unmodified from a fresh recursive clone of
`https://github.com/libjxl/libjxl` at tag **v0.12.0** (commit
`a7a9c787341cf703dede03c2009fa460cae5e5df`, shallow, with submodules).

| Directory | Upstream path | Upstream commit |
|---|---|---|
| `libjxl/lib` (+ `AUTHORS`, `LICENSE`, `PATENTS`) | `lib/`, repository root | libjxl v0.12.0 (`a7a9c787`) |
| `highway/` | `third_party/highway` | submodule `457c891775a7397bdb0376bb1031e6e027af1c48` |
| `skcms/` | `third_party/skcms` | submodule `96d9171c94b937a1b5f0293de7309ac16311b722` |

Every vendored file is byte-identical to upstream. Nothing was edited; the
subset was made only by leaving files out (tests, encoder, tools, benchmarks,
extras, Brotli, lcms2, libpng, libjpeg-turbo, docs, Highway tests/examples).
Brotli is not vendored: boxes and JPEG transcoding are compiled out.

Files that are ours, not upstream, live outside this directory in
`../src/main/cpp/`: `jxl_decode.cc`, `jxl_jni.cpp`, `CMakeLists.txt`, and the
hand-written replacements for CMake-generated headers in `generated/jxl/`
(`jxl_export.h`, `jxl_cms_export.h`, `jxl_threads_export.h`, `version.h`).

To update: re-clone the new tag with submodules, replace these directories,
update the hashes above, and rebuild all three ABIs.
