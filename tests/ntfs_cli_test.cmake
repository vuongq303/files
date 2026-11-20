execute_process(
    COMMAND "${fixture_writer}" fixtures
    WORKING_DIRECTORY "${workdir}"
    COMMAND_ERROR_IS_FATAL ANY
)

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

function(require_match actual pattern reason)
    if(NOT "${actual}" MATCHES "${pattern}")
        message(FATAL_ERROR "${reason}\nOutput: ${actual}")
    endif()
endfunction()

set(volume "ntfs-fixtures/volume.raw")
set(partition "ntfs-fixtures/partition.raw")
set(truncated "ntfs-fixtures/truncated.raw")
set(payload "ntfs-fixtures/payload.bin")
set(sha256 ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad)

foreach(source IN ITEMS volume partition truncated payload)
    file(SHA256 "${workdir}/${${source}}" ${source}_before)
endforeach()

foreach(command IN ITEMS scan recover report verify)
    run_cli(0 ${command} --help)
    require_match("${output}" "Usage: recovery ${command}" "Missing help for ${command}")
endforeach()

run_cli(0 scan --image "${volume}")
require_match("${output}" "26\t3\tready\t" "Deleted resident file missing from the scan")
require_match("${output}" "27\t8200\tready\tfragmented.bin" "Deleted fragmented file missing from the scan")
require_match("${output}" "28\t4096\treallocated\treallocated.bin" "Cluster reuse was not identified")
require_match("${output}" "29\t8200\tunsupported\tsparse.bin" "Sparse layout was not distinguished")
string(REGEX MATCH "torn.txt|live.txt" unexpected "${output}")
if(unexpected)
    message(FATAL_ERROR "Scan included a torn or live MFT record")
endif()

run_cli(0 scan --image "${partition}" --offset 32768)
require_match("${output}" "27\t8200\tready\tfragmented.bin" "Byte offset selected the wrong NTFS volume")
run_cli(0 scan --image "${partition}" --partition 1)
require_match("${output}" "27\t8200\tready\tfragmented.bin" "Partition index selected the wrong NTFS volume")

run_cli(0 report --image "${volume}")
string(JSON item_count LENGTH "${output}" files)
string(JSON summary_type TYPE "${output}" summary)
if(item_count LESS 4 OR NOT summary_type STREQUAL "OBJECT")
    message(FATAL_ERROR "NTFS JSON report omitted files or summary")
endif()
require_match("${output}" "\"fragmented.bin\"" "JSON report omitted the fragmented file")
require_match("${output}" "\"reallocated\"" "JSON report omitted recovery status")

run_cli(0 verify --file "${payload}" --sha256 "${sha256}")
require_match("${output}" "${sha256}" "Checksum verification omitted the computed SHA-256")
string(TOUPPER "${volume_before}" volume_digest_upper)
run_cli(0 verify --file "${volume}" --sha256 "${volume_digest_upper}")
require_match("${output}" "${volume_before}" "Multi-block SHA-256 did not match the independent digest")
run_cli(1 verify --file "${payload}" --sha256 "bb7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
run_cli(2 verify --file "${payload}" --sha256 "xyz")
require_match("${errors}" "--sha256" "Malformed digest lacked an argument diagnostic")

run_cli(1 scan --image "${truncated}")
require_match("${errors}" "Error:" "Truncated NTFS failed without an error diagnostic")

# Both files and output directory are on the build tree's backing filesystem.
file(MAKE_DIRECTORY "${workdir}/ntfs-fixtures/same-device")
run_cli(1 recover --image "${volume}" --record 26 --destination "ntfs-fixtures/same-device")
string(TOLOWER "${errors}" rejection)
require_match("${rejection}" "same|share|distinct|separate|different|physical|volume|storage"
    "Same-device rejection lacked a safety diagnostic")
file(GLOB unexpected LIST_DIRECTORIES true "${workdir}/ntfs-fixtures/same-device/*")
if(unexpected)
    message(FATAL_ERROR "Recovery wrote files to the source device")
endif()

foreach(source IN ITEMS volume partition truncated payload)
    file(SHA256 "${workdir}/${${source}}" after)
    if(NOT "${after}" STREQUAL "${${source}_before}")
        message(FATAL_ERROR "NTFS command changed ${${source}}")
    endif()
endforeach()
