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
