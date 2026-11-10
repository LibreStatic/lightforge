# Native JPEG XL decoder notices

This module vendors a decode-only subset of **libjxl 0.12.0** to decode JPEG XL
images on Android. Tests, encoder, tools, benchmarks, extras, Brotli (boxes and
JPEG transcoding are disabled) and the lcms2/libpng/libjpeg-turbo glue are not
included.

Bundled components and their licenses:

- `third_party/libjxl` - libjxl, BSD 3-Clause (`LICENSE`, `PATENTS`, `AUTHORS`).
- `third_party/highway` - Google Highway, dual-licensed Apache 2.0 or BSD
  3-Clause (`LICENSE`, `LICENSE-BSD3`); used under BSD 3-Clause.
- `third_party/skcms` - Skia's skcms color management, BSD 3-Clause
  (`LICENSE`); used for ICC conversion to sRGB.

libjxl source: <https://github.com/libjxl/libjxl>
