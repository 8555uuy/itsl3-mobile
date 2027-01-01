cmake_minimum_required(VERSION 3.22.1)
project(itsl3_android_native LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

get_filename_component(ITSL3_DESKTOP_CORE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../../desktop-core" ABSOLUTE)
add_subdirectory("${ITSL3_DESKTOP_CORE_DIR}" "${CMAKE_BINARY_DIR}/desktop-core")

add_library(itsl3core_jni SHARED itsl3_jni.cpp)
target_link_libraries(itsl3core_jni PRIVATE itsl3_core log)
