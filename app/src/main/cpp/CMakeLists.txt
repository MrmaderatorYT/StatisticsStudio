cmake_minimum_required(VERSION 3.22.1)

project("statengine")

add_library(
    statengine
    SHARED
    stat_engine.cpp
    dta_reader.cpp
    panel_mle.cpp
    native_stat_bridge.cpp
)

find_library(
    log-lib
    log
)

target_include_directories(statengine PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})

target_link_libraries(
    statengine
    ${log-lib}
    m
)
