cmake_minimum_required(VERSION 3.22.1)
project(redactame LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)

# Same flags used in the phone benchmark. They enable the int8 matrix instructions
# of the Dimensity chip, which make prompt reading faster.
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+i8mm" CACHE STRING "" FORCE)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL OFF CACHE BOOL "" FORCE)

# Gradle builds debug variants with -O0, which makes the model about 10 times slower. The
# native code is always compiled optimized, also in debug builds.
set(CMAKE_C_FLAGS_DEBUG "-O3 -DNDEBUG")
set(CMAKE_CXX_FLAGS_DEBUG "-O3 -DNDEBUG")

add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/llama.cpp llama.cpp)

add_library(redactame SHARED redactame_jni.cpp)
target_link_libraries(redactame llama log)