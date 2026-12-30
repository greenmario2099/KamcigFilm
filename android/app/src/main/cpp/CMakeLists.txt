cmake_minimum_required(VERSION 3.31)
project(film C)
set(CMAKE_C_STANDARD 11)
set(CMAKE_C_EXTENSIONS ON)
# The engine itself: the same source as the PC tools. Plain ARMv8 runs on every 64-bit phone. Newer instructions would bring nothing: until 0.6.1 the compiler was allowed
# half precision and dot products and used neither once. SVE is worse than useless: the cores have it, but Samsung switches it off, and using it crashes.
add_library(film SHARED filmjni.c)
target_include_directories(film PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/../../../../../engine/host)
target_compile_options(film PRIVATE -O3 -march=armv8-a -mtune=cortex-a78 -Wall -Werror=unused-variable -Wno-misleading-indentation)
target_link_libraries(film PRIVATE jnigraphics android log m dl)
target_link_options(film PRIVATE -Wl,-z,max-page-size=16384)
