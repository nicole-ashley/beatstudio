# Native libraries, built from sources downloaded at build time, so no third-party code is kept in
# this repository:
#   beatvorbis: the Ogg Vorbis encoder (libogg + libvorbis/vorbisenc, BSD licence) behind VorbisEncoder.kt.
#   beataubio:  aubio's beat tracker (GPL 3) behind AubioBeats.kt.
cmake_minimum_required(VERSION 3.22.1)
project(beatvorbis C)

include(FetchContent)
# URL_HASH: the build stops if a download is not exactly the archive checked here.
# SOURCE_SUBDIR points at a folder that does not exist, so FetchContent only downloads the sources
# and their own CMake files are not used: the few files we need are compiled below.
FetchContent_Declare(ogg
    URL https://github.com/xiph/ogg/archive/refs/tags/v1.3.5.tar.gz
    URL_HASH SHA256=f6f1b04cfa4e98b70ffe775d5e302d9c6b98541f05159af6de2d6617817ed7d6
    SOURCE_SUBDIR none)
FetchContent_Declare(vorbis
    URL https://github.com/xiph/vorbis/archive/refs/tags/v1.3.7.tar.gz
    URL_HASH SHA256=270c76933d0934e42c5ee0a54a36280e2d87af1de3cc3e584806357e237afd13
    SOURCE_SUBDIR none)
FetchContent_Declare(aubio
    URL https://github.com/aubio/aubio/archive/refs/tags/0.4.9.tar.gz
    URL_HASH SHA256=0f09bee62f752d2be3a620966f020e72a027fed6838d7e9389e8305507f12455
    SOURCE_SUBDIR none)
FetchContent_MakeAvailable(ogg vorbis aubio)

set(VORBIS_LIB ${vorbis_SOURCE_DIR}/lib)
add_library(beatvorbis SHARED
    vorbis_jni.c
    ${ogg_SOURCE_DIR}/src/bitwise.c
    ${ogg_SOURCE_DIR}/src/framing.c
    ${VORBIS_LIB}/analysis.c
    ${VORBIS_LIB}/bitrate.c
    ${VORBIS_LIB}/block.c
    ${VORBIS_LIB}/codebook.c
    ${VORBIS_LIB}/envelope.c
    ${VORBIS_LIB}/floor0.c
    ${VORBIS_LIB}/floor1.c
    ${VORBIS_LIB}/info.c
    ${VORBIS_LIB}/lookup.c
    ${VORBIS_LIB}/lpc.c
    ${VORBIS_LIB}/lsp.c
    ${VORBIS_LIB}/mapping0.c
    ${VORBIS_LIB}/mdct.c
    ${VORBIS_LIB}/psy.c
    ${VORBIS_LIB}/registry.c
    ${VORBIS_LIB}/res0.c
    ${VORBIS_LIB}/sharedbook.c
    ${VORBIS_LIB}/smallft.c
    ${VORBIS_LIB}/synthesis.c
    ${VORBIS_LIB}/vorbisenc.c
    ${VORBIS_LIB}/window.c)
# include/ogg/config_types.h is ours (libogg generates it with its own build).
target_include_directories(beatvorbis PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/include
    ${ogg_SOURCE_DIR}/include
    ${vorbis_SOURCE_DIR}/include
    ${VORBIS_LIB})
target_compile_definitions(beatvorbis PRIVATE HAVE_ALLOCA_H=1)
target_compile_options(beatvorbis PRIVATE -O2 -w)
target_link_libraries(beatvorbis m)
# 16 KB page alignment for Android 15+ devices (the default from NDK r28; this NDK may be older).
target_link_options(beatvorbis PRIVATE "-Wl,-z,max-page-size=16384" "-Wl,-z,common-page-size=16384")

# aubio: only what its tempo object needs, with its built-in FFT (Ooura) and no audio file I/O.
set(AUBIO_SRC ${aubio_SOURCE_DIR}/src)
add_library(beataubio SHARED
    aubio_jni.c
    ${AUBIO_SRC}/fvec.c
    ${AUBIO_SRC}/cvec.c
    ${AUBIO_SRC}/lvec.c
    ${AUBIO_SRC}/fmat.c
    ${AUBIO_SRC}/mathutils.c
    ${AUBIO_SRC}/vecutils.c
    ${AUBIO_SRC}/musicutils.c
    ${AUBIO_SRC}/utils/log.c
    ${AUBIO_SRC}/utils/hist.c
    ${AUBIO_SRC}/utils/scale.c
    ${AUBIO_SRC}/tempo/tempo.c
    ${AUBIO_SRC}/tempo/beattracking.c
    ${AUBIO_SRC}/onset/onset.c
    ${AUBIO_SRC}/onset/peakpicker.c
    ${AUBIO_SRC}/spectral/specdesc.c
    ${AUBIO_SRC}/spectral/phasevoc.c
    ${AUBIO_SRC}/spectral/fft.c
    ${AUBIO_SRC}/spectral/ooura_fft8g.c
    ${AUBIO_SRC}/spectral/statistics.c
    ${AUBIO_SRC}/spectral/awhitening.c
    ${AUBIO_SRC}/temporal/filter.c
    ${AUBIO_SRC}/temporal/biquad.c)
target_include_directories(beataubio PRIVATE ${AUBIO_SRC})
# What aubio's own build would put in config.h.
target_compile_definitions(beataubio PRIVATE
    HAVE_STDLIB_H=1 HAVE_STDIO_H=1 HAVE_MATH_H=1 HAVE_STRING_H=1 HAVE_LIMITS_H=1
    HAVE_STDARG_H=1 HAVE_ERRNO_H=1 HAVE_C99_VARARGS_MACROS=1)
target_compile_options(beataubio PRIVATE -O2 -w)
target_link_libraries(beataubio m)
target_link_options(beataubio PRIVATE "-Wl,-z,max-page-size=16384" "-Wl,-z,common-page-size=16384")
