cmake_minimum_required(VERSION 3.22)
project(ghost_model LANGUAGES C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
foreach(feature LLAMA_BUILD_COMMON LLAMA_BUILD_TESTS LLAMA_BUILD_EXAMPLES LLAMA_BUILD_TOOLS
    LLAMA_BUILD_SERVER LLAMA_CURL GGML_NATIVE GGML_OPENMP GGML_CPU_KLEIDIAI GGML_LLAMAFILE
    GGML_AVX GGML_AVX2 GGML_AVX512 GGML_FMA GGML_F16C GGML_BMI2 GGML_SSE42)
    set(${feature} OFF CACHE BOOL "" FORCE)
endforeach()
add_subdirectory("${LLAMA_SOURCE_DIR}" llama)
add_library(ghost_model SHARED ghost_model.cpp)
target_link_libraries(ghost_model PRIVATE llama)
target_link_options(ghost_model PRIVATE "-Wl,-z,max-page-size=16384")
