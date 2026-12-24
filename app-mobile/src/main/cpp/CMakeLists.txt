cmake_minimum_required(VERSION 3.22.1)
project(node_bridge)

add_library(node_bridge SHARED node_bridge.cpp)

find_library(log-lib log)
target_link_libraries(node_bridge ${log-lib} dl)

# Android packages native executable assets when named lib*.so. The Gradle
# staging task copies this executable into generated jniLibs for packaging.
add_executable(node_runner node_project_runner.cpp)
set_target_properties(node_runner PROPERTIES OUTPUT_NAME "libnode_runner.so")
target_link_libraries(node_runner dl)
add_dependencies(node_bridge node_runner)
if (NODE_RUNNER_STAGE)
    add_custom_command(TARGET node_runner POST_BUILD
        COMMAND ${CMAKE_COMMAND} -E make_directory "${NODE_RUNNER_STAGE}/${ANDROID_ABI}"
        COMMAND ${CMAKE_COMMAND} -E copy_if_different "$<TARGET_FILE:node_runner>" "${NODE_RUNNER_STAGE}/${ANDROID_ABI}/libnode_runner.so"
        COMMENT "Staging the Node project executable for Android packaging")
endif()

add_library(node_project_bridge SHARED node_project_bridge.cpp)


# MPV 崩溃信号落盘桥（个人版）：MPV 对接走 dev.jdtech.mpv MPVLib，本桥只剩信号处理
add_library(mpv_bridge SHARED mpv_bridge.cpp)
target_link_libraries(mpv_bridge ${log-lib})
