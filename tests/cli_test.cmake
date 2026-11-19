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

set(mbr "cli-fixtures/mbr.raw")
set(gpt "cli-fixtures/gpt4k.raw")
set(truncated "cli-fixtures/truncated.raw")
foreach(image IN ITEMS mbr gpt truncated)
    file(SHA256 "${workdir}/${${image}}" ${image}_before)
endforeach()

run_cli(0 --help)
require_match("${output}" "Advanced Recovery CLI" "Global help omitted the program name")
foreach(command IN ITEMS disks partitions read)
    run_cli(0 ${command} --help)
    require_match("${output}" "Usage: recovery ${command}" "Command help missing for ${command}")
endforeach()

run_cli(0 partitions --image "${mbr}")
require_match("${output}" "Scheme: MBR" "MBR fixture was misidentified")
require_match("${output}" "1\t8\t39\t0x07" "MBR partition bounds or type were incorrect")
require_match("${output}" "3\t64\t83\t0x0C" "MBR partition slot 3 was omitted or misread")

run_cli(0 partitions --image "${gpt}" --sector-size 4096)
require_match("${output}" "Scheme: GPT" "4 KiB GPT fixture was misidentified")
require_match("${output}" "1\t40\t60\tEBD0A0A2-B9E5-4433-87C0-68B6B72699C7"
    "GPT partition bounds or type were incorrect")

run_cli(0 read --image "${gpt}" --sector-size 4096 --lba 1 --count 1)
require_match("${output}" "^0000000000001000: 45 46 49 20 50 41 52 54"
    "Sector dump did not read the GPT signature at the 4 KiB byte offset")

run_cli(1 partitions --image "${truncated}")
require_match("${errors}" "Error:" "Truncated image did not produce a diagnostic")
run_cli(1 read --image "${mbr}" --lba 255 --count 2)
require_match("${errors}" "beyond" "Out-of-bounds sector read did not produce a bounds error")
run_cli(2 read --image "${mbr}" --lba 18446744073709551616)
require_match("${errors}" "--lba" "Overflowing LBA did not produce an argument diagnostic")
run_cli(2 partitions --image "${mbr}" --sector-size 1024)
require_match("${errors}" "--sector-size" "Unsupported sector size did not produce an argument diagnostic")
run_cli(2 read --lba 0)
require_match("${errors}" "--image" "Missing source did not produce an argument diagnostic")

foreach(image IN ITEMS mbr gpt truncated)
    file(SHA256 "${workdir}/${${image}}" after)
    if(NOT "${after}" STREQUAL "${${image}_before}")
        message(FATAL_ERROR "Reading ${${image}} changed its SHA-256")
    endif()
endforeach()
