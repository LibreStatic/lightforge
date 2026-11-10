// JNI bridge for the JPEG XL decoder. Inputs are direct ByteBuffers (no copy of the file into
// the Java heap and no GC-blocking critical sections during long decodes). The API passes only
// primitives, arrays and the target Bitmap, so nothing here constructs Java objects by name.
#include <android/bitmap.h>
#include <jni.h>

#include <memory>
#include <vector>

#include "jxl_decode.h"

namespace {

using lightforge_jxl::StillInfo;

bool BufferView(JNIEnv* env, jobject buffer, jint length, const uint8_t** data, size_t* size) {
  if (buffer == nullptr || length <= 0) return false;
  void* p = env->GetDirectBufferAddress(buffer);
  if (p == nullptr) return false;
  jlong capacity = env->GetDirectBufferCapacity(buffer);
  if (capacity < length) return false;
  *data = static_cast<const uint8_t*>(p);
  *size = static_cast<size_t>(length);
  return true;
}

}  // namespace

// Returns { width, height, orientation, flags, bitsPerSample, exponentBits, transferFunction,
// primaries, intensityTarget } or null when the data is not a decodable JPEG XL header.
// flags: bit0 animation, bit1 alpha, bit2 gray, bit3 ICC-only color profile, bit4 premultiplied.
extern "C" JNIEXPORT jintArray JNICALL
Java_com_librestatic_lightforge_core_jxl_JxlNative_nativeReadInfo(JNIEnv* env, jobject,
                                                                  jobject buffer, jint length) {
  const uint8_t* data;
  size_t size;
  if (!BufferView(env, buffer, length, &data, &size)) return nullptr;
  StillInfo info;
  if (lightforge_jxl::ReadInfo(data, size, &info) != lightforge_jxl::kOk) return nullptr;
  jint flags = (info.has_animation ? 1 : 0) | (info.has_alpha ? 2 : 0) | (info.is_gray ? 4 : 0) |
               (info.has_icc ? 8 : 0) | (info.alpha_premultiplied ? 16 : 0);
  jint values[9] = {static_cast<jint>(info.width),
                    static_cast<jint>(info.height),
                    static_cast<jint>(info.orientation),
                    flags,
                    static_cast<jint>(info.bits_per_sample),
                    static_cast<jint>(info.exponent_bits),
                    info.transfer_function,
                    info.primaries,
                    static_cast<jint>(info.intensity_target)};
  jintArray out = env->NewIntArray(9);
  if (out != nullptr) env->SetIntArrayRegion(out, 0, 9, values);
  return out;
}

// The original ICC profile, or null when the file has none to read.
extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_librestatic_lightforge_core_jxl_JxlNative_nativeReadIcc(JNIEnv* env, jobject,
                                                                 jobject buffer, jint length) {
  const uint8_t* data;
  size_t size;
  if (!BufferView(env, buffer, length, &data, &size)) return nullptr;
  std::vector<uint8_t> icc;
  if (lightforge_jxl::ReadIcc(data, size, &icc) != lightforge_jxl::kOk || icc.empty()) {
    return nullptr;
  }
  jbyteArray out = env->NewByteArray(static_cast<jsize>(icc.size()));
  if (out != nullptr) {
    env->SetByteArrayRegion(out, 0, static_cast<jsize>(icc.size()),
                            reinterpret_cast<const jbyte*>(icc.data()));
  }
  return out;
}

// Decodes into an ARGB_8888 (premultiplied) bitmap whose size is the requested, already
// oriented, output size. Returns 0 on success, otherwise a lightforge_jxl::Status.
extern "C" JNIEXPORT jint JNICALL
Java_com_librestatic_lightforge_core_jxl_JxlNative_nativeDecode(JNIEnv* env, jobject,
                                                                jobject buffer, jint length,
                                                                jobject bitmap, jint frameIndex,
                                                                jboolean previewOnly,
                                                                jint memoryBudgetMb) {
  const uint8_t* data;
  size_t size;
  if (!BufferView(env, buffer, length, &data, &size) || bitmap == nullptr || frameIndex < 0) {
    return lightforge_jxl::kInvalidInput;
  }
  AndroidBitmapInfo bmp;
  if (AndroidBitmap_getInfo(env, bitmap, &bmp) != ANDROID_BITMAP_RESULT_SUCCESS ||
      bmp.format != ANDROID_BITMAP_FORMAT_RGBA_8888) {
    return lightforge_jxl::kBadTarget;
  }
  void* pixels = nullptr;
  if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS ||
      pixels == nullptr) {
    return lightforge_jxl::kBadTarget;
  }
  lightforge_jxl::DecodeOptions options;
  options.frame_index = static_cast<uint32_t>(frameIndex);
  options.preview_only = previewOnly == JNI_TRUE;
  if (memoryBudgetMb > 0) options.memory_budget = uint64_t{static_cast<uint32_t>(memoryBudgetMb)} << 20;
  int status = lightforge_jxl::DecodeToRgba(data, size, static_cast<uint8_t*>(pixels), bmp.width,
                                            bmp.height, bmp.stride, options);
  AndroidBitmap_unlockPixels(env, bitmap);
  return status;
}

// Decodes an opaque PQ/HLG Rec.2100 still into an RGBA_F16 bitmap of exactly the oriented image
// size, keeping the codestream's transfer encoding. kUnsupported means "use nativeDecode".
extern "C" JNIEXPORT jint JNICALL
Java_com_librestatic_lightforge_core_jxl_JxlNative_nativeDecodeHdr(JNIEnv* env, jobject,
                                                                   jobject buffer, jint length,
                                                                   jobject bitmap) {
  const uint8_t* data;
  size_t size;
  if (!BufferView(env, buffer, length, &data, &size) || bitmap == nullptr) {
    return lightforge_jxl::kInvalidInput;
  }
  AndroidBitmapInfo bmp;
  if (AndroidBitmap_getInfo(env, bitmap, &bmp) != ANDROID_BITMAP_RESULT_SUCCESS ||
      bmp.format != ANDROID_BITMAP_FORMAT_RGBA_F16) {
    return lightforge_jxl::kBadTarget;
  }
  void* pixels = nullptr;
  if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS ||
      pixels == nullptr) {
    return lightforge_jxl::kBadTarget;
  }
  int status = lightforge_jxl::DecodeToHdrHalf(data, size, static_cast<uint16_t*>(pixels),
                                               bmp.width, bmp.height, bmp.stride);
  AndroidBitmap_unlockPixels(env, bitmap);
  return status;
}

// ---- Animation sessions -------------------------------------------------------------------
// The direct buffer passed to nativeAnimOpen must stay referenced by the caller until
// nativeAnimClose. A session is used by one thread at a time.

// info: { width, height (oriented), numLoops (0 = forever), hasAlpha }. Returns the handle, or 0.
extern "C" JNIEXPORT jlong JNICALL
Java_com_librestatic_lightforge_core_jxl_JxlNative_nativeAnimOpen(JNIEnv* env, jobject,
                                                                  jobject buffer, jint length,
                                                                  jintArray info) {
  const uint8_t* data;
  size_t size;
  if (!BufferView(env, buffer, length, &data, &size) || info == nullptr ||
      env->GetArrayLength(info) < 4) {
    return 0;
  }
  int status = 0;
  std::unique_ptr<lightforge_jxl::Animation> anim =
      lightforge_jxl::Animation::Open(data, size, &status);
  if (!anim) return 0;
  jint values[4] = {static_cast<jint>(anim->width()), static_cast<jint>(anim->height()),
                    static_cast<jint>(anim->num_loops()), anim->has_alpha() ? 1 : 0};
  env->SetIntArrayRegion(info, 0, 4, values);
  return reinterpret_cast<jlong>(anim.release());
}

// meta: { durationMs, isLast }. Returns 0, kEndOfAnimation (5) after the last frame, or an error.
extern "C" JNIEXPORT jint JNICALL
Java_com_librestatic_lightforge_core_jxl_JxlNative_nativeAnimNext(JNIEnv* env, jobject,
                                                                  jlong handle, jobject bitmap,
                                                                  jintArray meta) {
  auto* anim = reinterpret_cast<lightforge_jxl::Animation*>(handle);
  if (anim == nullptr || bitmap == nullptr || meta == nullptr || env->GetArrayLength(meta) < 2) {
    return lightforge_jxl::kInvalidInput;
  }
  AndroidBitmapInfo bmp;
  if (AndroidBitmap_getInfo(env, bitmap, &bmp) != ANDROID_BITMAP_RESULT_SUCCESS ||
      bmp.format != ANDROID_BITMAP_FORMAT_RGBA_8888) {
    return lightforge_jxl::kBadTarget;
  }
  void* pixels = nullptr;
  if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS ||
      pixels == nullptr) {
    return lightforge_jxl::kBadTarget;
  }
  uint32_t duration = 0;
  bool is_last = false;
  int status = anim->NextFrame(static_cast<uint8_t*>(pixels), bmp.width, bmp.height, bmp.stride,
                               &duration, &is_last);
  AndroidBitmap_unlockPixels(env, bitmap);
  jint values[2] = {static_cast<jint>(duration), is_last ? 1 : 0};
  env->SetIntArrayRegion(meta, 0, 2, values);
  return status;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_librestatic_lightforge_core_jxl_JxlNative_nativeAnimRewind(JNIEnv*, jobject,
                                                                    jlong handle) {
  auto* anim = reinterpret_cast<lightforge_jxl::Animation*>(handle);
  return anim == nullptr ? lightforge_jxl::kInvalidInput : anim->Rewind();
}

extern "C" JNIEXPORT void JNICALL
Java_com_librestatic_lightforge_core_jxl_JxlNative_nativeAnimClose(JNIEnv*, jobject,
                                                                   jlong handle) {
  delete reinterpret_cast<lightforge_jxl::Animation*>(handle);
}
