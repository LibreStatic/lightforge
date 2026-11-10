cmake_minimum_required(VERSION 3.22.1)
project(lightforge_jxl LANGUAGES C CXX)

# Decode-only libjxl (BSD-3) + Highway runtime dispatch + skcms for ICC -> sRGB. Boxes and JPEG
# transcoding are compiled out, so Brotli is not needed; no encoder, no lcms2.
set(JXL_THIRD_PARTY ${CMAKE_CURRENT_SOURCE_DIR}/../../../third_party)
set(LIBJXL_ROOT ${JXL_THIRD_PARTY}/libjxl)
set(HWY_ROOT ${JXL_THIRD_PARTY}/highway)
set(SKCMS_ROOT ${JXL_THIRD_PARTY}/skcms)

file(GLOB_RECURSE LIBJXL_SOURCES CONFIGURE_DEPENDS ${LIBJXL_ROOT}/lib/jxl/*.cc)
list(APPEND LIBJXL_SOURCES
    ${LIBJXL_ROOT}/lib/threads/thread_parallel_runner.cc
    ${LIBJXL_ROOT}/lib/threads/thread_parallel_runner_internal.cc)
set(HWY_SOURCES
    ${HWY_ROOT}/hwy/abort.cc
    ${HWY_ROOT}/hwy/aligned_allocator.cc
    ${HWY_ROOT}/hwy/per_target.cc
    ${HWY_ROOT}/hwy/print.cc
    ${HWY_ROOT}/hwy/targets.cc
    ${HWY_ROOT}/hwy/timer.cc)
set(SKCMS_SOURCES ${SKCMS_ROOT}/skcms.cc ${SKCMS_ROOT}/src/skcms_TransformBaseline.cc)

add_library(lightforge_jxl_core STATIC
    jxl_decode.cc ${LIBJXL_SOURCES} ${HWY_SOURCES} ${SKCMS_SOURCES})
set_target_properties(lightforge_jxl_core PROPERTIES
    POSITION_INDEPENDENT_CODE ON
    CXX_STANDARD 17
    CXX_STANDARD_REQUIRED ON
    CXX_VISIBILITY_PRESET hidden
    VISIBILITY_INLINES_HIDDEN ON)
target_include_directories(lightforge_jxl_core
    PUBLIC ${CMAKE_CURRENT_SOURCE_DIR}
    PRIVATE
        ${CMAKE_CURRENT_SOURCE_DIR}/generated
        ${LIBJXL_ROOT}
        ${LIBJXL_ROOT}/lib/include
        ${HWY_ROOT}
        ${SKCMS_ROOT})
# jxl_decode.h consumers only need our header; libjxl headers stay private to the core target
# except for the JNI file, which does not use them.
target_compile_definitions(lightforge_jxl_core PRIVATE
    JXL_STATIC_DEFINE
    JXL_CMS_STATIC_DEFINE
    JXL_THREADS_STATIC_DEFINE
    JXL_INTERNAL_LIBRARY_BUILD
    JPEGXL_ENABLE_BOXES=0
    JPEGXL_ENABLE_TRANSCODE_JPEG=0
    JPEGXL_ENABLE_SKCMS=1
    SKCMS_DISABLE_HSW
    SKCMS_DISABLE_SKX)
target_compile_options(lightforge_jxl_core PRIVATE
    -O2 -fno-exceptions -fno-rtti -ffunction-sections -fdata-sections
    -Wno-psabi -Wno-unused-parameter -Wno-deprecated-declarations)
if(ANDROID_ABI STREQUAL "armeabi-v7a")
    # Highway needs VFPv4 for its NEON FMA path; every armeabi-v7a device that runs Android 11+
    # (minSdk 30) has it.
    target_compile_options(lightforge_jxl_core PRIVATE -mfpu=neon-vfpv4)
endif()
find_package(Threads REQUIRED)
target_link_libraries(lightforge_jxl_core PUBLIC Threads::Threads)

if(ANDROID)
    add_library(lightforge_jxl SHARED jxl_jni.cpp)
    target_compile_options(lightforge_jxl PRIVATE -O2 -fno-exceptions -fno-rtti)
    target_link_libraries(lightforge_jxl PRIVATE lightforge_jxl_core jnigraphics log)
    target_link_options(lightforge_jxl PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL)
endif()
