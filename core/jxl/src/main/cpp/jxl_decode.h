// JNI-free JPEG XL decoding helpers built on libjxl. Kept separate from jxl_jni.cpp so the
// logic can be exercised from a host build.
#ifndef LIGHTFORGE_JXL_DECODE_H_
#define LIGHTFORGE_JXL_DECODE_H_

#include <cstddef>
#include <cstdint>
#include <memory>
#include <vector>

namespace lightforge_jxl {

struct StillInfo {
  uint32_t width = 0;   // Codestream size, before applying the orientation.
  uint32_t height = 0;
  uint32_t orientation = 1;  // EXIF-style 1..8.
  bool has_animation = false;
  bool has_alpha = false;
  bool alpha_premultiplied = false;
  bool is_gray = false;
  uint32_t bits_per_sample = 8;
  uint32_t exponent_bits = 0;  // > 0 means floating point samples.
  int transfer_function = 0;   // JxlTransferFunction, 0 when the profile is ICC-only.
  int primaries = 0;           // JxlPrimaries, 0 when the profile is ICC-only.
  float intensity_target = 255.f;
  bool has_icc = false;  // The original color profile is an ICC blob, not a known encoding.
};

enum Status : int {
  kOk = 0,
  kInvalidInput = 1,
  kUnsupported = 2,
  kOutOfMemory = 3,
  kBadTarget = 4,
  kEndOfAnimation = 5,
};

// Parses the header only. Returns kOk on success.
int ReadInfo(const uint8_t* data, size_t size, StillInfo* info);

// Copies the original ICC profile, when the image carries one. Empty when it does not.
int ReadIcc(const uint8_t* data, size_t size, std::vector<uint8_t>* icc);

struct DecodeOptions {
  uint32_t frame_index = 0;  // Coalesced frame to decode (animation support lands later).
  bool preview_only = false;  // Stop at the DC (1:8) pass when the codestream offers it.
  // Cap on the memory libjxl itself may allocate for this decode (output buffers excluded);
  // exceeding it fails the decode instead of letting a crafted header exhaust the process.
  uint64_t memory_budget = 1024ull * 1024 * 1024;
};

// Decodes one frame as sRGB RGBA8 (premultiplied alpha, EXIF orientation applied) into `out`,
// resampled with a box filter to out_width x out_height. out_stride is in bytes; the target
// must keep the oriented aspect ratio and never exceed the oriented size.
int DecodeToRgba(const uint8_t* data, size_t size, uint8_t* out, uint32_t out_width,
                 uint32_t out_height, size_t out_stride, const DecodeOptions& options);

// Decodes an opaque PQ or HLG BT.2100 (Rec.2020 primaries) still at full oriented size into
// `out` as RGBA half floats in the codestream's own transfer encoding (values 0..1, alpha 1),
// without any color conversion. Returns kUnsupported for other encodings, images with alpha, or
// images above kMaxHdrPixels so callers can fall back to the sRGB path.
constexpr uint64_t kMaxHdrPixels = 8ull * 1000 * 1000;
int DecodeToHdrHalf(const uint8_t* data, size_t size, uint16_t* out, uint32_t width,
                    uint32_t height, size_t out_stride);

// Sequential frame decoder for animations (a still is a one-frame animation). The caller must
// keep `data` alive for the lifetime of the object and use it from one thread at a time.
class Animation {
 public:
  ~Animation();
  // Returns null and sets *status when the data is not decodable or too large.
  static std::unique_ptr<Animation> Open(const uint8_t* data, size_t size, int* status);

  uint32_t width() const;   // Oriented size.
  uint32_t height() const;
  uint32_t num_loops() const;  // 0 means loop forever.
  bool has_alpha() const;

  // Decodes the next coalesced frame as sRGB RGBA8 (premultiplied), box-filtered to
  // out_width x out_height. Returns kEndOfAnimation after the last frame; call Rewind() to
  // start over.
  int NextFrame(uint8_t* out, uint32_t out_width, uint32_t out_height, size_t out_stride,
                uint32_t* duration_ms, bool* is_last);
  int Rewind();

 private:
  struct Impl;
  explicit Animation(std::unique_ptr<Impl> impl);
  std::unique_ptr<Impl> impl_;
};

}  // namespace lightforge_jxl

#endif
