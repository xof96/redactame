cmake_minimum_required(VERSION 3.22.1)
project(redactame LANGUAGES CXX)

add_library(redactame SHARED redactame_jni.cpp)
target_link_libraries(redactame log)