cmake_minimum_required(VERSION 3.22.1)
project(bojo LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

find_package(oboe REQUIRED CONFIG)

add_library(bojo SHARED
    native-lib.cpp
    AudioEngine.cpp
)

# Includes a partir desta pasta: "core/Board.h", "pedals/HallPedal.h", "dsp/Hall.h".
target_include_directories(bojo PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
target_link_libraries(bojo oboe::oboe log)
