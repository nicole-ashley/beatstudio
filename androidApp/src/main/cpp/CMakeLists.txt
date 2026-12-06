# The Ogg Vorbis encoder (libogg + libvorbis/vorbisenc, BSD licence) behind LibVorbisEncoder.kt.
# The sources are downloaded at build time, so no third-party code is kept in this repository.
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
FetchContent_MakeAvailable(ogg vorbis)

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
