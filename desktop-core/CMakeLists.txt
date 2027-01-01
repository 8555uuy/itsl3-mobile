cmake_minimum_required(VERSION 3.21)
project(itsl3_desktop_core LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

if(NOT TARGET itsl3_miniz)
    add_library(itsl3_miniz STATIC third_party/miniz/miniz.c)
    target_include_directories(itsl3_miniz PUBLIC ${CMAKE_CURRENT_SOURCE_DIR}/third_party/miniz)
endif()

if(NOT TARGET itsl3_tweetnacl)
    add_library(itsl3_tweetnacl STATIC third_party/tweetnacl/tweetnacl.c)
    target_include_directories(itsl3_tweetnacl PUBLIC ${CMAKE_CURRENT_SOURCE_DIR}/third_party/tweetnacl)
endif()

file(GLOB ITSL3_CORE_SOURCES CONFIGURE_DEPENDS ${CMAKE_CURRENT_SOURCE_DIR}/src/core/*.cpp)
add_library(itsl3_core STATIC ${ITSL3_CORE_SOURCES})
target_include_directories(itsl3_core PUBLIC ${CMAKE_CURRENT_SOURCE_DIR}/include)
target_link_libraries(itsl3_core PRIVATE itsl3_miniz itsl3_tweetnacl)
target_compile_options(itsl3_core PRIVATE -w)
