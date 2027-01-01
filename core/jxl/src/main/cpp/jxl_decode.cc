#include "jxl_decode.h"

#include <jxl/cms.h>
#include <jxl/decode.h>
#include <jxl/memory_manager.h>
#include <jxl/thread_parallel_runner.h>

#include <algorithm>
#include <atomic>
#include <cstdlib>
#include <memory>
#include <new>
#include <thread>

namespace lightforge_jxl {
namespace {

struct DecoderDeleter {
  void operator()(JxlDecoder* d) const { JxlDecoderDestroy(d); }
};
using DecoderPtr = std::unique_ptr<JxlDecoder, DecoderDeleter>;

struct RunnerDeleter {
  void operator()(void* r) const { JxlThreadParallelRunnerDestroy(r); }
};
using RunnerPtr = std::unique_ptr<void, RunnerDeleter>;

// Images larger than this are rejected instead of risking an OOM kill (~512 MB of RGBA).
constexpr uint64_t kMaxPixels = 128ull * 1000 * 1000;
// Above this many target pixels the box filter reads from a full-size RGBA buffer instead of
// accumulating while libjxl streams pixels (accumulators cost 16 bytes per target pixel).
constexpr uint64_t kMaxAccumulatedPixels = 4ull * 1000 * 1000;
constexpr uint64_t kMaxAnimationPixels = 16ull * 1000 * 1000;
// Threads only pay off on larger images. The DC pass uses them too: libjxl still renders it at full
// size, which is most of the cost of a thumbnail.
constexpr uint64_t kThreadedMinPixels = 2ull * 1000 * 1000;

JxlPixelFormat Rgba8() { return JxlPixelFormat{4, JXL_TYPE_UINT8, JXL_NATIVE_ENDIAN, 0}; }

uint32_t OrientedWidth(const JxlBasicInfo& i, bool keep) {
  return (!keep && i.orientation >= JXL_ORIENT_TRANSPOSE) ? i.ysize : i.xsize;
}

void FillInfo(const JxlBasicInfo& b, StillInfo* info) {
  info->width = b.xsize;
  info->height = b.ysize;
  info->orientation = b.orientation;
  info->has_animation = b.have_animation != 0;
  info->has_alpha = b.alpha_bits > 0;
  info->alpha_premultiplied = b.alpha_premultiplied != 0;
  info->is_gray = b.num_color_channels == 1;
  info->bits_per_sample = b.bits_per_sample;
  info->exponent_bits = b.exponent_bits_per_sample;
  info->intensity_target = b.intensity_target;
}

// Box-filter accumulator fed with source rows in any order. Source pixel (x, y) of an
// src_w x src_h image maps to target pixel (x * tw / src_w, y * th / src_h).
// Byte-capped allocator handed to libjxl so a tiny file declaring a huge image cannot make the
// decoder allocate without bound (grid/modular decoding allocates full-frame planes).
class MemoryCap {
 public:
  explicit MemoryCap(uint64_t budget) : budget_(budget) {
    manager_.opaque = this;
    manager_.alloc = &Alloc;
    manager_.free = &Free;
  }
  MemoryCap(const MemoryCap&) = delete;
  MemoryCap& operator=(const MemoryCap&) = delete;
  const JxlMemoryManager* manager() const { return &manager_; }

 private:
  static constexpr size_t kHeader = 16;  // Keeps the returned block 16-byte aligned.
  static void* Alloc(void* opaque, size_t size) {
    auto* self = static_cast<MemoryCap*>(opaque);
    const uint64_t total = uint64_t{size} + kHeader;
    if (total < size) return nullptr;
    if (self->used_.fetch_add(total, std::memory_order_relaxed) + total > self->budget_) {
      self->used_.fetch_sub(total, std::memory_order_relaxed);
      return nullptr;
    }
    auto* block = static_cast<uint8_t*>(malloc(static_cast<size_t>(total)));
    if (block == nullptr) {
      self->used_.fetch_sub(total, std::memory_order_relaxed);
      return nullptr;
    }
    *reinterpret_cast<uint64_t*>(block) = total;
    return block + kHeader;
  }
  static void Free(void* opaque, void* address) {
    if (address == nullptr) return;
    auto* self = static_cast<MemoryCap*>(opaque);
    uint8_t* block = static_cast<uint8_t*>(address) - kHeader;
    self->used_.fetch_sub(*reinterpret_cast<uint64_t*>(block), std::memory_order_relaxed);
    free(block);
  }

  JxlMemoryManager manager_ = {};
  std::atomic<uint64_t> used_{0};
  const uint64_t budget_;
};
constexpr uint64_t kDefaultAnimationBudget = 512ull * 1024 * 1024;
constexpr uint64_t kHeaderBudget = 64ull * 1024 * 1024;  // ReadInfo / ReadIcc.
constexpr uint64_t kHdrBudget = 768ull * 1024 * 1024;

class BoxAccumulator {
 public:
  BoxAccumulator(uint32_t src_w, uint32_t src_h, uint32_t tw, uint32_t th)
      : src_w_(src_w), src_h_(src_h), tw_(tw), th_(th) {
    sums_.reset(new (std::nothrow) uint32_t[static_cast<size_t>(tw) * th * 4]());
    col_count_.assign(tw, 0);
    row_count_.assign(th, 0);
    for (uint32_t x = 0; x < src_w; ++x) ++col_count_[MapX(x)];
    for (uint32_t y = 0; y < src_h; ++y) ++row_count_[MapY(y)];
  }
  bool ok() const { return sums_ != nullptr; }
  uint32_t MapX(uint32_t x) const { return static_cast<uint32_t>(uint64_t{x} * tw_ / src_w_); }
  uint32_t MapY(uint32_t y) const { return static_cast<uint32_t>(uint64_t{y} * th_ / src_h_); }

  // `premultiply` converts straight-alpha input while accumulating.
  void AddRun(size_t x, size_t y, size_t n, const uint8_t* px, bool premultiply) {
    if (y >= src_h_) return;
    uint32_t* row = sums_.get() + static_cast<size_t>(MapY(static_cast<uint32_t>(y))) * tw_ * 4;
    for (size_t i = 0; i < n && x + i < src_w_; ++i, px += 4) {
      uint32_t* d = row + static_cast<size_t>(MapX(static_cast<uint32_t>(x + i))) * 4;
      uint32_t a = px[3];
      uint32_t r = px[0], g = px[1], b = px[2];
      if (premultiply && a != 255) {
        r = (r * a + 127) / 255;
        g = (g * a + 127) / 255;
        b = (b * a + 127) / 255;
      }
      // libjxl may call the image-out callback from several runner threads at once, and runs
      // from different groups can land in the same target pixel along group borders, so the
      // sums are added atomically (uncontended almost everywhere, hence cheap).
      __atomic_fetch_add(&d[0], r, __ATOMIC_RELAXED);
      __atomic_fetch_add(&d[1], g, __ATOMIC_RELAXED);
      __atomic_fetch_add(&d[2], b, __ATOMIC_RELAXED);
      __atomic_fetch_add(&d[3], a, __ATOMIC_RELAXED);
    }
  }

  void Write(uint8_t* out, size_t stride) const {
    for (uint32_t ty = 0; ty < th_; ++ty) {
      uint8_t* o = out + static_cast<size_t>(ty) * stride;
      const uint32_t* s = sums_.get() + static_cast<size_t>(ty) * tw_ * 4;
      for (uint32_t tx = 0; tx < tw_; ++tx, o += 4, s += 4) {
        uint64_t count = uint64_t{col_count_[tx]} * row_count_[ty];
        if (count == 0) count = 1;
        for (int c = 0; c < 4; ++c) o[c] = static_cast<uint8_t>((s[c] + count / 2) / count);
      }
    }
  }

 private:
  uint32_t src_w_, src_h_, tw_, th_;
  std::unique_ptr<uint32_t[]> sums_;
  std::vector<uint32_t> col_count_, row_count_;
};

struct CallbackState {
  BoxAccumulator* acc;
  bool premultiply;
};

void PixelsCallback(void* opaque, size_t x, size_t y, size_t n, const void* pixels) {
  auto* s = static_cast<CallbackState*>(opaque);
  s->acc->AddRun(x, y, n, static_cast<const uint8_t*>(pixels), s->premultiply);
}

void PremultiplyInPlace(uint8_t* px, size_t count) {
  for (size_t i = 0; i < count; ++i, px += 4) {
    uint32_t a = px[3];
    if (a == 255) continue;
    px[0] = static_cast<uint8_t>((px[0] * a + 127) / 255);
    px[1] = static_cast<uint8_t>((px[1] * a + 127) / 255);
    px[2] = static_cast<uint8_t>((px[2] * a + 127) / 255);
  }
}

// Converts to sRGB; failure is not fatal, libjxl then outputs the original profile.
void RequestSrgbOutput(JxlDecoder* d, const JxlBasicInfo& basic) {
  JxlDecoderSetCms(d, *JxlGetDefaultCms());
  // Filled by hand: JxlColorEncodingSetToSRGB lives in the (not vendored) encoder.
  JxlColorEncoding srgb = {};
  srgb.color_space = basic.num_color_channels == 1 ? JXL_COLOR_SPACE_GRAY : JXL_COLOR_SPACE_RGB;
  srgb.white_point = JXL_WHITE_POINT_D65;
  srgb.primaries = JXL_PRIMARIES_SRGB;
  srgb.transfer_function = JXL_TRANSFER_FUNCTION_SRGB;
  srgb.rendering_intent = JXL_RENDERING_INTENT_PERCEPTUAL;
  JxlDecoderSetOutputColorProfile(d, &srgb, nullptr, 0);
}

// Box-filters a full-size premultiplied RGBA frame one target row at a time.
void BoxDownscale(const uint8_t* src, uint32_t src_w, uint32_t src_h, uint8_t* out,
                  uint32_t out_width, uint32_t out_height, size_t out_stride) {
  std::vector<uint32_t> row(size_t{out_width} * 4);
  std::vector<uint32_t> col_count(out_width, 0);
  for (uint32_t x = 0; x < src_w; ++x) ++col_count[uint64_t{x} * out_width / src_w];
  uint32_t y = 0;
  for (uint32_t ty = 0; ty < out_height; ++ty) {
    std::fill(row.begin(), row.end(), 0u);
    uint32_t rows = 0;
    for (; y < src_h && uint64_t{y} * out_height / src_h == ty; ++y, ++rows) {
      const uint8_t* s = src + size_t{y} * src_w * 4;
      for (uint32_t x = 0; x < src_w; ++x, s += 4) {
        uint32_t* r = &row[size_t{static_cast<uint32_t>(uint64_t{x} * out_width / src_w)} * 4];
        r[0] += s[0];
        r[1] += s[1];
        r[2] += s[2];
        r[3] += s[3];
      }
    }
    uint8_t* o = out + static_cast<size_t>(ty) * out_stride;
    for (uint32_t tx = 0; tx < out_width; ++tx, o += 4) {
      uint64_t count = std::max<uint64_t>(1, uint64_t{col_count[tx]} * rows);
      for (int c = 0; c < 4; ++c) {
        o[c] = static_cast<uint8_t>((row[size_t{tx} * 4 + c] + count / 2) / count);
      }
    }
  }
}

}  // namespace

int ReadInfo(const uint8_t* data, size_t size, StillInfo* info) {
  MemoryCap memory(kHeaderBudget);
  DecoderPtr dec(JxlDecoderCreate(memory.manager()));
  if (!dec) return kOutOfMemory;
  // Keep the codestream orientation so callers see the original value and size.
  JxlDecoderSetKeepOrientation(dec.get(), JXL_TRUE);
  if (JxlDecoderSubscribeEvents(dec.get(), JXL_DEC_BASIC_INFO | JXL_DEC_COLOR_ENCODING) !=
      JXL_DEC_SUCCESS) {
    return kInvalidInput;
  }
  if (JxlDecoderSetInput(dec.get(), data, size) != JXL_DEC_SUCCESS) return kInvalidInput;
  JxlDecoderCloseInput(dec.get());
  bool have_basic = false;
  for (;;) {
    JxlDecoderStatus st = JxlDecoderProcessInput(dec.get());
    if (st == JXL_DEC_BASIC_INFO) {
      JxlBasicInfo b;
      if (JxlDecoderGetBasicInfo(dec.get(), &b) != JXL_DEC_SUCCESS) return kInvalidInput;
      FillInfo(b, info);
      have_basic = true;
    } else if (st == JXL_DEC_COLOR_ENCODING) {
      JxlColorEncoding enc;
      if (JxlDecoderGetColorAsEncodedProfile(dec.get(), JXL_COLOR_PROFILE_TARGET_ORIGINAL,
                                             &enc) == JXL_DEC_SUCCESS) {
        info->transfer_function = enc.transfer_function;
        info->primaries = enc.primaries;
        info->has_icc = false;
      } else {
        info->has_icc = true;
      }
      return have_basic ? kOk : kInvalidInput;
    } else if (st == JXL_DEC_SUCCESS) {
      return have_basic ? kOk : kInvalidInput;
    } else {
      return kInvalidInput;
    }
  }
}

int ReadIcc(const uint8_t* data, size_t size, std::vector<uint8_t>* icc) {
  icc->clear();
  MemoryCap memory(kHeaderBudget);
  DecoderPtr dec(JxlDecoderCreate(memory.manager()));
  if (!dec) return kOutOfMemory;
  if (JxlDecoderSubscribeEvents(dec.get(), JXL_DEC_COLOR_ENCODING) != JXL_DEC_SUCCESS) {
    return kInvalidInput;
  }
  if (JxlDecoderSetInput(dec.get(), data, size) != JXL_DEC_SUCCESS) return kInvalidInput;
  JxlDecoderCloseInput(dec.get());
  if (JxlDecoderProcessInput(dec.get()) != JXL_DEC_COLOR_ENCODING) return kInvalidInput;
  size_t len = 0;
  if (JxlDecoderGetICCProfileSize(dec.get(), JXL_COLOR_PROFILE_TARGET_ORIGINAL, &len) !=
          JXL_DEC_SUCCESS ||
      len == 0) {
    return kOk;
  }
  icc->resize(len);
  if (JxlDecoderGetColorAsICCProfile(dec.get(), JXL_COLOR_PROFILE_TARGET_ORIGINAL, icc->data(),
                                     len) != JXL_DEC_SUCCESS) {
    icc->clear();
    return kInvalidInput;
  }
  return kOk;
}

int DecodeToRgba(const uint8_t* data, size_t size, uint8_t* out, uint32_t out_width,
                 uint32_t out_height, size_t out_stride, const DecodeOptions& options) {
  MemoryCap memory(options.memory_budget);
  DecoderPtr dec(JxlDecoderCreate(memory.manager()));
  if (!dec) return kOutOfMemory;
  JxlDecoder* d = dec.get();

  int events = JXL_DEC_BASIC_INFO | JXL_DEC_FULL_IMAGE;
  if (options.preview_only) events |= JXL_DEC_FRAME_PROGRESSION;
  if (JxlDecoderSubscribeEvents(d, events) != JXL_DEC_SUCCESS) return kInvalidInput;
  if (options.preview_only) JxlDecoderSetProgressiveDetail(d, kDC);
  if (options.frame_index > 0) JxlDecoderSkipFrames(d, options.frame_index);
  if (JxlDecoderSetInput(d, data, size) != JXL_DEC_SUCCESS) return kInvalidInput;
  JxlDecoderCloseInput(d);

  const JxlPixelFormat format = Rgba8();
  JxlBasicInfo basic;
  bool have_basic = false;
  uint32_t src_w = 0, src_h = 0;
  bool premultiply = false;
  RunnerPtr runner;
  std::unique_ptr<uint8_t[]> staging;  // Full-size RGBA when streaming is not possible.
  std::unique_ptr<BoxAccumulator> acc;
  CallbackState cb_state{nullptr, false};
  bool direct = false;  // Decode straight into `out`.
  uint8_t* target_buf = nullptr;
  bool flushed = false;
  bool done = false;

  while (!done) {
    JxlDecoderStatus st = JxlDecoderProcessInput(d);
    switch (st) {
      case JXL_DEC_BASIC_INFO: {
        if (JxlDecoderGetBasicInfo(d, &basic) != JXL_DEC_SUCCESS) return kInvalidInput;
        have_basic = true;
        src_w = OrientedWidth(basic, false);
        src_h = (basic.orientation >= JXL_ORIENT_TRANSPOSE) ? basic.xsize : basic.ysize;
        uint64_t px = uint64_t{src_w} * src_h;
        if (src_w == 0 || src_h == 0 || px > kMaxPixels) return kUnsupported;
        if (out_width == 0 || out_height == 0 || out_width > src_w || out_height > src_h) {
          return kBadTarget;
        }
        premultiply = basic.alpha_bits > 0 && !basic.alpha_premultiplied;
        RequestSrgbOutput(d, basic);

        direct = out_width == src_w && out_height == src_h;
        if (px >= kThreadedMinPixels) {
          unsigned n = std::max(1u, std::min(4u, std::thread::hardware_concurrency()));
          if (n > 1) {
            runner.reset(JxlThreadParallelRunnerCreate(nullptr, n));
            if (runner) {
              JxlDecoderSetParallelRunner(d, JxlThreadParallelRunner, runner.get());
            }
          }
        }
        break;
      }
      case JXL_DEC_NEED_IMAGE_OUT_BUFFER: {
        if (!have_basic) return kInvalidInput;
        size_t need = 0;
        if (JxlDecoderImageOutBufferSize(d, &format, &need) != JXL_DEC_SUCCESS) {
          return kInvalidInput;
        }
        const uint64_t target_px = uint64_t{out_width} * out_height;
        if (direct && out_stride == size_t{out_width} * 4) {
          target_buf = out;
        } else if (!direct && target_px <= kMaxAccumulatedPixels) {
          acc.reset(new (std::nothrow) BoxAccumulator(src_w, src_h, out_width, out_height));
          if (!acc || !acc->ok()) return kOutOfMemory;
          cb_state = CallbackState{acc.get(), premultiply};
          if (JxlDecoderSetImageOutCallback(d, &format, PixelsCallback, &cb_state) !=
              JXL_DEC_SUCCESS) {
            return kInvalidInput;
          }
          break;
        } else {
          staging.reset(new (std::nothrow) uint8_t[need]);
          if (!staging) return kOutOfMemory;
          target_buf = staging.get();
        }
        if (JxlDecoderSetImageOutBuffer(d, &format, target_buf, need) != JXL_DEC_SUCCESS) {
          return kInvalidInput;
        }
        break;
      }
      case JXL_DEC_FRAME_PROGRESSION:
        if (options.preview_only && !flushed) {
          // Fires once the DC pass is available; later passes are not worth waiting for.
          if (JxlDecoderFlushImage(d) == JXL_DEC_SUCCESS) {
            flushed = true;
            done = true;
          }
        }
        break;
      case JXL_DEC_FULL_IMAGE:
        done = true;
        break;
      case JXL_DEC_SUCCESS:
        done = true;
        break;
      case JXL_DEC_NEED_MORE_INPUT:
      case JXL_DEC_ERROR:
      default:
        return kInvalidInput;
    }
  }
  if (!have_basic) return kInvalidInput;

  if (acc) {
    acc->Write(out, out_stride);
    return kOk;
  }
  // Buffer paths: `target_buf` holds a full-size straight/premultiplied RGBA frame.
  if (premultiply) PremultiplyInPlace(target_buf, size_t{src_w} * src_h);
  if (target_buf == out) return kOk;
  if (direct) {
    for (uint32_t y = 0; y < src_h; ++y) {
      std::copy_n(target_buf + size_t{y} * src_w * 4, size_t{src_w} * 4,
                  out + static_cast<size_t>(y) * out_stride);
    }
    return kOk;
  }
  BoxDownscale(target_buf, src_w, src_h, out, out_width, out_height, out_stride);
  return kOk;
}

int DecodeToHdrHalf(const uint8_t* data, size_t size, uint16_t* out, uint32_t width,
                    uint32_t height, size_t out_stride) {
  MemoryCap memory(kHdrBudget);
  DecoderPtr dec(JxlDecoderCreate(memory.manager()));
  if (!dec) return kOutOfMemory;
  JxlDecoder* d = dec.get();
  if (JxlDecoderSubscribeEvents(d, JXL_DEC_BASIC_INFO | JXL_DEC_COLOR_ENCODING |
                                       JXL_DEC_FULL_IMAGE) != JXL_DEC_SUCCESS) {
    return kInvalidInput;
  }
  if (JxlDecoderSetInput(d, data, size) != JXL_DEC_SUCCESS) return kInvalidInput;
  JxlDecoderCloseInput(d);

  const JxlPixelFormat format = {4, JXL_TYPE_FLOAT16, JXL_NATIVE_ENDIAN, 0};
  RunnerPtr runner;
  bool have_basic = false;
  for (;;) {
    switch (JxlDecoderProcessInput(d)) {
      case JXL_DEC_BASIC_INFO: {
        JxlBasicInfo basic;
        if (JxlDecoderGetBasicInfo(d, &basic) != JXL_DEC_SUCCESS) return kInvalidInput;
        have_basic = true;
        if (basic.have_animation || basic.alpha_bits > 0 || basic.num_color_channels != 3) {
          return kUnsupported;
        }
        const uint32_t w = OrientedWidth(basic, false);
        const uint32_t h = (basic.orientation >= JXL_ORIENT_TRANSPOSE) ? basic.xsize : basic.ysize;
        if (w != width || h != height) return kBadTarget;
        if (uint64_t{w} * h > kMaxHdrPixels) return kUnsupported;
        if (out_stride != size_t{w} * 8) return kBadTarget;
        if (uint64_t{w} * h >= kThreadedMinPixels) {
          unsigned n = std::max(1u, std::min(4u, std::thread::hardware_concurrency()));
          if (n > 1) {
            runner.reset(JxlThreadParallelRunnerCreate(nullptr, n));
            if (runner) JxlDecoderSetParallelRunner(d, JxlThreadParallelRunner, runner.get());
          }
        }
        break;
      }
      case JXL_DEC_COLOR_ENCODING: {
        if (!have_basic) return kInvalidInput;
        JxlColorEncoding enc;
        if (JxlDecoderGetColorAsEncodedProfile(d, JXL_COLOR_PROFILE_TARGET_ORIGINAL, &enc) !=
            JXL_DEC_SUCCESS) {
          return kUnsupported;  // ICC-only profile.
        }
        const bool hdr_transfer = enc.transfer_function == JXL_TRANSFER_FUNCTION_PQ ||
                                  enc.transfer_function == JXL_TRANSFER_FUNCTION_HLG;
        if (enc.color_space != JXL_COLOR_SPACE_RGB || !hdr_transfer ||
            enc.primaries != JXL_PRIMARIES_2100) {
          return kUnsupported;
        }
        // Keep the data in the original encoding: the output profile defaults to it.
        break;
      }
      case JXL_DEC_NEED_IMAGE_OUT_BUFFER: {
        size_t need = 0;
        if (JxlDecoderImageOutBufferSize(d, &format, &need) != JXL_DEC_SUCCESS ||
            need != size_t{width} * height * 8 ||
            JxlDecoderSetImageOutBuffer(d, &format, out, need) != JXL_DEC_SUCCESS) {
          return kInvalidInput;
        }
        break;
      }
      case JXL_DEC_FULL_IMAGE:
      case JXL_DEC_SUCCESS:
        return have_basic ? kOk : kInvalidInput;
      default:
        return kInvalidInput;
    }
  }
}

struct Animation::Impl {
  MemoryCap memory{kDefaultAnimationBudget};  // Declared first: outlives the decoder.
  const uint8_t* data = nullptr;
  size_t size = 0;
  DecoderPtr dec;
  RunnerPtr runner;
  JxlBasicInfo basic = {};
  uint32_t width = 0, height = 0;
  bool premultiply = false;
  std::unique_ptr<uint8_t[]> staging;
  size_t staging_size = 0;

  int Start() {
    dec.reset(JxlDecoderCreate(memory.manager()));
    if (!dec) return kOutOfMemory;
    JxlDecoder* d = dec.get();
    if (JxlDecoderSubscribeEvents(d, JXL_DEC_BASIC_INFO | JXL_DEC_FRAME | JXL_DEC_FULL_IMAGE) !=
        JXL_DEC_SUCCESS) {
      return kInvalidInput;
    }
    if (JxlDecoderSetInput(d, data, size) != JXL_DEC_SUCCESS) return kInvalidInput;
    JxlDecoderCloseInput(d);
    if (JxlDecoderProcessInput(d) != JXL_DEC_BASIC_INFO ||
        JxlDecoderGetBasicInfo(d, &basic) != JXL_DEC_SUCCESS) {
      return kInvalidInput;
    }
    width = OrientedWidth(basic, false);
    height = (basic.orientation >= JXL_ORIENT_TRANSPOSE) ? basic.xsize : basic.ysize;
    // Animations are held as full RGBA frames, so their budget is tighter than stills.
    if (width == 0 || height == 0 || uint64_t{width} * height > kMaxAnimationPixels) {
      return kUnsupported;
    }
    premultiply = basic.alpha_bits > 0 && !basic.alpha_premultiplied;
    RequestSrgbOutput(d, basic);
    if (uint64_t{width} * height >= kThreadedMinPixels) {
      unsigned n = std::max(1u, std::min(4u, std::thread::hardware_concurrency()));
      if (n > 1) {
        runner.reset(JxlThreadParallelRunnerCreate(nullptr, n));
        if (runner) JxlDecoderSetParallelRunner(d, JxlThreadParallelRunner, runner.get());
      }
    }
    return kOk;
  }
};

Animation::Animation(std::unique_ptr<Impl> impl) : impl_(std::move(impl)) {}
Animation::~Animation() = default;

std::unique_ptr<Animation> Animation::Open(const uint8_t* data, size_t size, int* status) {
  std::unique_ptr<Impl> impl(new (std::nothrow) Impl());
  if (!impl) {
    *status = kOutOfMemory;
    return nullptr;
  }
  impl->data = data;
  impl->size = size;
  *status = impl->Start();
  if (*status != kOk) return nullptr;
  std::unique_ptr<Animation> anim(new (std::nothrow) Animation(std::move(impl)));
  if (!anim) *status = kOutOfMemory;
  return anim;
}

uint32_t Animation::width() const { return impl_->width; }
uint32_t Animation::height() const { return impl_->height; }
uint32_t Animation::num_loops() const {
  return impl_->basic.have_animation ? impl_->basic.animation.num_loops : 1;
}
bool Animation::has_alpha() const { return impl_->basic.alpha_bits > 0; }

int Animation::Rewind() { return impl_->Start(); }

int Animation::NextFrame(uint8_t* out, uint32_t out_width, uint32_t out_height,
                         size_t out_stride, uint32_t* duration_ms, bool* is_last) {
  Impl& m = *impl_;
  if (out_width == 0 || out_height == 0 || out_width > m.width || out_height > m.height) {
    return kBadTarget;
  }
  JxlDecoder* d = m.dec.get();
  const JxlPixelFormat format = Rgba8();
  *duration_ms = 0;
  *is_last = false;
  for (;;) {
    switch (JxlDecoderProcessInput(d)) {
      case JXL_DEC_FRAME: {
        JxlFrameHeader header;
        if (JxlDecoderGetFrameHeader(d, &header) != JXL_DEC_SUCCESS) return kInvalidInput;
        uint64_t num = m.basic.have_animation ? m.basic.animation.tps_numerator : 1;
        uint64_t den = m.basic.have_animation ? m.basic.animation.tps_denominator : 1;
        // duration is in ticks of den/num seconds.
        uint64_t ms = num == 0 ? 0 : (uint64_t{header.duration} * den * 1000) / num;
        *duration_ms = static_cast<uint32_t>(std::min<uint64_t>(ms, 3600ull * 1000));
        *is_last = header.is_last != 0;
        break;
      }
      case JXL_DEC_NEED_IMAGE_OUT_BUFFER: {
        size_t need = 0;
        if (JxlDecoderImageOutBufferSize(d, &format, &need) != JXL_DEC_SUCCESS) {
          return kInvalidInput;
        }
        if (m.staging_size < need) {
          m.staging.reset(new (std::nothrow) uint8_t[need]);
          if (!m.staging) {
            m.staging_size = 0;
            return kOutOfMemory;
          }
          m.staging_size = need;
        }
        if (JxlDecoderSetImageOutBuffer(d, &format, m.staging.get(), need) != JXL_DEC_SUCCESS) {
          return kInvalidInput;
        }
        break;
      }
      case JXL_DEC_FULL_IMAGE: {
        uint8_t* frame = m.staging.get();
        if (m.premultiply) PremultiplyInPlace(frame, size_t{m.width} * m.height);
        if (out_width == m.width && out_height == m.height) {
          for (uint32_t y = 0; y < m.height; ++y) {
            std::copy_n(frame + size_t{y} * m.width * 4, size_t{m.width} * 4,
                        out + static_cast<size_t>(y) * out_stride);
          }
        } else {
          BoxDownscale(frame, m.width, m.height, out, out_width, out_height, out_stride);
        }
        return kOk;
      }
      case JXL_DEC_SUCCESS:
        return kEndOfAnimation;
      default:
        return kInvalidInput;
    }
  }
}

}  // namespace lightforge_jxl
