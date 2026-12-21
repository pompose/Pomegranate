cmake_minimum_required(VERSION 3.20)
project(PomegranateOCR LANGUAGES C CXX)
set(cpp "${SOURCES}/Tesseract4Android-4.9.0/tesseract4android/src/main/cpp")
add_subdirectory("${cpp}" native)

# Tesseract4Android globs all .cpp files. Use the bundled Tesseract's own
# legacy exclusion list, in the directory where the JNI target is defined.
file(READ "${cpp}/tesseract/src/CMakeLists.txt" upstream)
string(REGEX MATCH "set\\(TESSERACT_SRC_LEGACY[^)]+\\)" legacy "${upstream}")
string(REGEX MATCHALL "src/[a-z0-9_]+/[a-z0-9_]+\\.cpp" files "${legacy}")
list(LENGTH files count)
if(NOT count EQUAL 62)
    message(FATAL_ERROR "Review Tesseract legacy source list")
endif()
list(TRANSFORM files PREPEND "${cpp}/tesseract/src/")
set_source_files_properties(${files} TARGET_DIRECTORY tesseract PROPERTIES HEADER_FILE_ONLY ON)
target_compile_definitions(tesseract PRIVATE DISABLED_LEGACY_ENGINE
    TESSERACT_DISABLE_DEBUG_FONTS TESSERACT_IMAGEDATA_AS_PIX)

foreach(lib jpeg pngx leptonica tesseract)
    target_compile_options(${lib} PRIVATE -Oz -ffunction-sections -fdata-sections -flto=thin)
    target_link_options(${lib} PRIVATE -flto=thin -Wl,--gc-sections -Wl,--icf=safe
        "-Wl,--version-script=${SOURCES}/${lib}.map" -Wl,--pack-dyn-relocs=android+relr)
endforeach()
