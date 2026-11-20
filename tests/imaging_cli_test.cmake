function(run_cli expected)
    execute_process(
        COMMAND "${cli}" ${ARGN}
        WORKING_DIRECTORY "${workdir}"
        RESULT_VARIABLE code
        OUTPUT_VARIABLE stdout
        ERROR_VARIABLE stderr
        ENCODING UTF-8
        TIMEOUT 15
    )
    if(NOT "${code}" STREQUAL "${expected}")
        message(FATAL_ERROR
            "recovery ${ARGN} exited with ${code}, expected ${expected}\n${stdout}\n${stderr}")
    endif()
    set(output "${stdout}" PARENT_SCOPE)
    set(errors "${stderr}" PARENT_SCOPE)
endfunction()

set(dir "imaging-cli-fixtures")
set(source "${dir}/input.raw")
set(destination "${dir}/output.raw")
file(MAKE_DIRECTORY "${workdir}/${dir}")
string(REPEAT "RAW sector payload! " 64 content)
file(WRITE "${workdir}/${source}" "${content}")
file(SHA256 "${workdir}/${source}" before)

run_cli(0 image --help)
if(NOT output MATCHES "Usage: recovery image" OR NOT output MATCHES "--resume")
    message(FATAL_ERROR "Imaging help omitted usage or the resume option")
endif()
run_cli(2 image --image "${source}" --output "${destination}" --retries 11)
if(NOT errors MATCHES "retries")
    message(FATAL_ERROR "Invalid retry limit did not identify --retries")
endif()

run_cli(1 image --image "${source}" --output "${destination}")
string(TOLOWER "${errors}" rejection)
if(NOT rejection MATCHES "same|share|distinct|separate|different|physical|volume|storage")
    message(FATAL_ERROR "Imaging did not explain why same-device output was rejected")
endif()
if(EXISTS "${workdir}/${destination}" OR EXISTS "${workdir}/${destination}.recovery-state.tsv")
    message(FATAL_ERROR "Imaging wrote the RAW or checkpoint to the source device")
endif()

file(SHA256 "${workdir}/${source}" after)
if(NOT before STREQUAL after)
    message(FATAL_ERROR "Imaging changed the source RAW")
endif()
