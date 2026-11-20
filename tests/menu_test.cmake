string(RANDOM LENGTH 12 ALPHABET "0123456789abcdef" tail)
set(root "${workdir}/menu-${case}-${tail}")
file(MAKE_DIRECTORY "${root}")

function(run_menu keys)
    file(WRITE "${root}/stdin.txt" "${keys}")
    execute_process(
        COMMAND "${cli}"
        WORKING_DIRECTORY "${root}"
        INPUT_FILE "${root}/stdin.txt"
        RESULT_VARIABLE code
        OUTPUT_VARIABLE stdout
        ERROR_VARIABLE stderr
        ENCODING UTF-8
        TIMEOUT 20
    )
    if(NOT code STREQUAL "0")
        message(FATAL_ERROR "Interactive menu exited with ${code}\n${stdout}\n${stderr}")
    endif()
    set(transcript "${stdout}\n${stderr}" PARENT_SCOPE)
endfunction()

if(case STREQUAL "prompt")
    run_menu("invalid-menu-choice\n0\n")
    if(NOT transcript MATCHES "Advanced Recovery CLI" OR NOT transcript MATCHES "Menu chính")
        message(FATAL_ERROR "Launching without arguments did not display the recovery menu\n${transcript}")
    endif()
    if(NOT transcript MATCHES "Lựa chọn không hợp lệ")
        message(FATAL_ERROR "Invalid menu input did not produce a retry diagnostic\n${transcript}")
    endif()
elseif(case STREQUAL "destination_alias")
    set(source_dir "${root}/Dữ liệu nguồn")
    set(source "${source_dir}/nguồn NTFS.raw")
    set(alias "${root}/Thư mục liên kết")
    file(MAKE_DIRECTORY "${source_dir}")
    execute_process(
        COMMAND "${fixture_writer}" menu_fixture
        WORKING_DIRECTORY "${source_dir}"
        COMMAND_ERROR_IS_FATAL ANY
    )
    if(CMAKE_HOST_WIN32)
        file(TO_NATIVE_PATH "${source_dir}" native_source)
        file(TO_NATIVE_PATH "${alias}" native_alias)
        execute_process(
            COMMAND cmd.exe /d /c mklink /J "${native_alias}" "${native_source}"
            RESULT_VARIABLE link_code
            OUTPUT_QUIET
            ERROR_QUIET
        )
        if(NOT link_code STREQUAL "0" OR NOT IS_DIRECTORY "${alias}")
            message("SKIP: unable to create destination alias in this Windows filesystem")
            return()
        endif()
    else()
        file(CREATE_LINK "${source_dir}" "${alias}" SYMBOLIC RESULT link_code)
        if(NOT link_code STREQUAL "0")
            message("SKIP: unable to create destination alias in this filesystem")
            return()
        endif()
    endif()

    file(SHA256 "${source}" before)
    file(SHA256 "${alias}/nguồn NTFS.raw" alias_digest)
    if(NOT alias_digest STREQUAL before)
        message(FATAL_ERROR "The aliased test path did not resolve to the source directory")
    endif()
    run_menu("2\n${source}\n1\n0\n${alias}/phục hồi chưa tạo\n0\n0\n")
    if(NOT transcript MATCHES "Đích không hợp lệ" OR
       NOT transcript MATCHES "same filesystem|share a backing disk|shares the source disk")
        message(FATAL_ERROR "Unsafe aliased destination did not produce a storage diagnostic\n${transcript}")
    endif()
    if(EXISTS "${source_dir}/phục hồi chưa tạo")
        message(FATAL_ERROR "A destination was created through a same-device alias")
    endif()
    file(GLOB source_contents RELATIVE "${source_dir}" "${source_dir}/*")
    if(NOT source_contents STREQUAL "nguồn NTFS.raw")
        message(FATAL_ERROR "Unsafe destination selection wrote files near the source: ${source_contents}")
    endif()
    file(SHA256 "${source}" after)
    if(NOT before STREQUAL after)
        message(FATAL_ERROR "Rejected destination changed the source image")
    endif()

    if(CMAKE_HOST_WIN32)
        # Without /S, rmdir removes only the junction itself.
        execute_process(COMMAND cmd.exe /d /c rmdir "${native_alias}" COMMAND_ERROR_IS_FATAL ANY)
    else()
        file(REMOVE "${alias}")
    endif()
else()
    message(FATAL_ERROR "Unknown menu test ${case}")
endif()

file(REMOVE_RECURSE "${root}")
