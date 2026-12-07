cmake_minimum_required(VERSION 3.22.1)
project(ramforge_native C)

add_library(
    ramforge_native
    SHARED
    ramforge_native.c
)

# Align ELF LOAD segments to 16KB for Android 15/16/17 16KB page-size devices
target_link_options(ramforge_native PRIVATE "-Wl,-z,max-page-size=16384")

find_library(log-lib log)
find_library(egl-lib EGL)
find_library(glesv3-lib GLESv3)

target_link_libraries(
    ramforge_native
    ${log-lib}
    ${egl-lib}
    ${glesv3-lib}
)
