add_executable(recovery_tests recovery_tests.cpp)
target_compile_features(recovery_tests PRIVATE cxx_std_20)
target_link_libraries(recovery_tests PRIVATE recovery_core)

if(WIN32)
    target_compile_definitions(recovery_tests PRIVATE WIN32_LEAN_AND_MEAN NOMINMAX)
endif()

foreach(test IN ITEMS image_readers image_large mbr mbr_extended mbr_bounds volume_boot_records
                      gpt gpt_backup gpt_invalid gpt_truncated gpt_large read_error)
    add_test(NAME unit.${test} COMMAND recovery_tests ${test})
endforeach()
set_tests_properties(unit.image_large PROPERTIES SKIP_RETURN_CODE 77)

add_test(
    NAME integration.cli
    COMMAND "${CMAKE_COMMAND}"
        "-Dcli=$<TARGET_FILE:recovery>"
        "-Dfixture_writer=$<TARGET_FILE:recovery_tests>"
        "-Dworkdir=${CMAKE_CURRENT_BINARY_DIR}"
        -P "${CMAKE_CURRENT_SOURCE_DIR}/cli_test.cmake"
)

add_executable(recovery_ntfs_tests ntfs_tests.cpp)
target_link_libraries(recovery_ntfs_tests PRIVATE recovery_core)

foreach(test IN ITEMS scan content damage offset session session_errors)
    add_test(NAME unit.ntfs_${test} COMMAND recovery_ntfs_tests ${test})
endforeach()

add_test(
    NAME integration.ntfs_cli
    COMMAND "${CMAKE_COMMAND}"
        "-Dcli=$<TARGET_FILE:recovery>"
        "-Dfixture_writer=$<TARGET_FILE:recovery_ntfs_tests>"
        "-Dworkdir=${CMAKE_CURRENT_BINARY_DIR}"
        -P "${CMAKE_CURRENT_SOURCE_DIR}/ntfs_cli_test.cmake"
)

add_executable(recovery_imaging_tests imaging_tests.cpp)
target_link_libraries(recovery_imaging_tests PRIVATE recovery_core)

foreach(test IN ITEMS copy retries resume tamper exclusive)
    add_test(NAME unit.imaging_${test} COMMAND recovery_imaging_tests ${test})
endforeach()

add_test(
    NAME integration.imaging_cli
    COMMAND "${CMAKE_COMMAND}"
        "-Dcli=$<TARGET_FILE:recovery>"
        "-Dworkdir=${CMAKE_CURRENT_BINARY_DIR}"
        -P "${CMAKE_CURRENT_SOURCE_DIR}/imaging_cli_test.cmake"
)

foreach(test IN ITEMS prompt destination_alias)
    add_test(
        NAME integration.menu_${test}
        COMMAND "${CMAKE_COMMAND}"
            "-Dcli=$<TARGET_FILE:recovery>"
            "-Dfixture_writer=$<TARGET_FILE:recovery_ntfs_tests>"
            "-Dworkdir=${CMAKE_CURRENT_BINARY_DIR}"
            "-Dcase=${test}"
            -P "${CMAKE_CURRENT_SOURCE_DIR}/menu_test.cmake"
    )
endforeach()
set_tests_properties(integration.menu_destination_alias PROPERTIES SKIP_REGULAR_EXPRESSION "SKIP: unable to create destination alias")

if(CMAKE_SYSTEM_NAME STREQUAL "Linux")
    find_package(Python3 QUIET COMPONENTS Interpreter)
    if(Python3_Interpreter_FOUND)
        add_test(
            NAME integration.menu_recovery
            COMMAND "${Python3_EXECUTABLE}" "${CMAKE_CURRENT_SOURCE_DIR}/menu_recovery_test.py"
                "$<TARGET_FILE:recovery>" "$<TARGET_FILE:recovery_ntfs_tests>"
                "${CMAKE_CURRENT_BINARY_DIR}"
        )
        set_tests_properties(integration.menu_recovery PROPERTIES SKIP_RETURN_CODE 77)
    endif()
endif()
