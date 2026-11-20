cmake_minimum_required(VERSION 3.25)
project(AdvancedRecoveryCLI VERSION 0.2.0 LANGUAGES CXX)

set(CMAKE_CXX_EXTENSIONS OFF)

if(WIN32 AND NOT CMAKE_SIZEOF_VOID_P EQUAL 8)
    message(FATAL_ERROR "Advanced Recovery CLI requires a 64-bit Windows target. Use -A x64 with Visual Studio.")
endif()

add_library(recovery_core STATIC
    src/reader.cpp
    src/partitions.cpp
    src/ntfs.cpp
    src/sha256.cpp
    src/destination.cpp
    src/image_file.cpp
    src/imaging.cpp
    src/session_recovery.cpp
)
target_include_directories(recovery_core PUBLIC include)
target_compile_features(recovery_core PUBLIC cxx_std_20)

add_executable(recovery src/main.cpp src/recovery_commands.cpp src/image_command.cpp src/menu.cpp)
set_target_properties(recovery PROPERTIES WIN32_EXECUTABLE OFF)
target_link_libraries(recovery PRIVATE recovery_core)
target_compile_definitions(recovery PRIVATE RECOVERY_VERSION="${PROJECT_VERSION}")

if(WIN32)
    target_sources(recovery_core PRIVATE src/disks_windows.cpp src/volumes_windows.cpp)
    target_link_libraries(recovery_core PRIVATE setupapi)
    target_compile_definitions(recovery_core PRIVATE WIN32_LEAN_AND_MEAN NOMINMAX UNICODE _UNICODE)
    target_compile_definitions(recovery PRIVATE WIN32_LEAN_AND_MEAN NOMINMAX UNICODE _UNICODE)
    if(MINGW)
        target_link_options(recovery PRIVATE -municode)
        option(RECOVERY_STATIC_MINGW_RUNTIME "Link the MinGW C++ runtime into recovery.exe" ON)
        if(RECOVERY_STATIC_MINGW_RUNTIME)
            target_link_options(recovery PRIVATE -static)
        endif()
    endif()
endif()

foreach(target IN ITEMS recovery_core recovery)
    if(MSVC)
        target_compile_options(${target} PRIVATE /W4 /permissive- /utf-8)
    elseif(CMAKE_CXX_COMPILER_ID MATCHES "GNU|Clang")
        target_compile_options(${target} PRIVATE -Wall -Wextra -Wpedantic)
    endif()
endforeach()

include(CTest)
if(BUILD_TESTING)
    add_subdirectory(tests)
endif()
