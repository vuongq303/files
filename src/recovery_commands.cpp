#include "cli.hpp"

#include "recovery/destination.hpp"
#include "recovery/ntfs.hpp"
#include "recovery/partitions.hpp"
#include "recovery/sha256.hpp"

#include <algorithm>
#include <iostream>
#include <optional>
#include <vector>

namespace recovery::cli {
namespace {

struct Options {
    std::optional<std::filesystem::path> image;
    std::optional<std::uint32_t> sector;
    std::optional<std::uint64_t> offset;
    std::optional<std::uint32_t> partition;
    std::optional<std::uint64_t> record;
    std::optional<std::filesystem::path> destination;
    std::optional<std::filesystem::path> file;
    std::optional<std::string> digest;
};

Options parse_options(std::span<const std::string> args, std::string_view command)
{
    Options options;
    const bool verifying = command == "verify";
    const bool recovering = command == "recover";
    for (std::size_t index = 0; index < args.size(); ++index) {
        const auto& flag = args[index];
        const auto value = [&]() -> const std::string& {
            if (++index >= args.size() || args[index].empty() || args[index].starts_with("--")) {
                throw UsageError("Missing value for " + flag + ".");
            }
            return args[index];
        };

        if (!verifying && flag == "--image" && !options.image) {
            options.image = utf8_path(value());
        } else if (!verifying && flag == "--sector-size" && !options.sector) {
            options.sector = parse_number<std::uint32_t>(flag, value());
        } else if (!verifying && flag == "--offset" && !options.offset) {
            options.offset = parse_number<std::uint64_t>(flag, value());
        } else if (!verifying && flag == "--partition" && !options.partition) {
            options.partition = parse_number<std::uint32_t>(flag, value());
        } else if (recovering && flag == "--record" && !options.record) {
            options.record = parse_number<std::uint64_t>(flag, value());
        } else if (recovering && flag == "--destination" && !options.destination) {
            options.destination = utf8_path(value());
        } else if (verifying && flag == "--file" && !options.file) {
            options.file = utf8_path(value());
        } else if (verifying && flag == "--sha256" && !options.digest) {
            options.digest = value();
        } else {
            throw UsageError("Unknown or repeated option: " + safe_text(flag) + ".");
        }
    }
    if (verifying) {
        if (!options.file || !options.digest) {
            throw UsageError("verify requires --file and --sha256.");
        }
        if (options.digest->size() != 64 ||
            options.digest->find_first_not_of("0123456789abcdefABCDEF") != std::string::npos) {
            throw UsageError("--sha256 requires exactly 64 hexadecimal digits.");
        }
        for (auto& character : *options.digest) {
            if (character >= 'A' && character <= 'F') {
                character = static_cast<char>(character - 'A' + 'a');
            }
        }
    } else {
        if (!options.image) {
            throw UsageError(std::string(command) + " requires --image PATH.");
        }
        if (options.sector && options.sector != 512 && options.sector != 4096) {
            throw UsageError("--sector-size must be 512 or 4096.");
        }
        if (options.offset && options.partition) {
            throw UsageError("--offset and --partition are mutually exclusive.");
        }
        if (options.partition == 0) {
            throw UsageError("--partition requires a partition number greater than zero.");
        }
        if (options.offset && *options.offset % options.sector.value_or(512) != 0) {
            throw UsageError("--offset must be a multiple of the logical sector size.");
        }
        if (recovering && (!options.record || !options.destination)) {
            throw UsageError("recover requires --record and --destination.");
        }
    }
    return options;
}

struct Region {
    std::uint64_t offset;
    std::uint64_t length;
};

Region volume_region(Reader& reader, const Options& options)
{
    if (options.partition) {
        const auto table = read_partitions(reader);
        for (const auto& warning : table.warnings) {
            std::cerr << "Warning: " << safe_text(warning) << '\n';
        }
        const auto item = std::ranges::find(table.partitions, *options.partition, &Partition::number);
        if (item == table.partitions.end()) {
            throw std::runtime_error("The requested partition is not available in the image.");
        }
        const auto sector = reader.sector_size();
        return {item->first_lba * sector, (item->last_lba - item->first_lba + 1) * sector};
    }
    const auto offset = options.offset.value_or(0);
    if (offset >= reader.size()) {
        throw std::out_of_range("NTFS volume offset lies outside the image.");
    }
    return {offset, reader.size() - offset};
}

std::string_view status_text(NtfsRecoveryStatus status)
{
    switch (status) {
    case NtfsRecoveryStatus::ready: return "ready";
    case NtfsRecoveryStatus::reallocated: return "reallocated";
    case NtfsRecoveryStatus::allocation_unknown: return "allocation_unknown";
    case NtfsRecoveryStatus::unsupported: return "unsupported";
    case NtfsRecoveryStatus::corrupt: return "corrupt";
    }
    return "unknown";
}

void write_json_string(std::string_view string)
{
    constexpr std::string_view hex = "0123456789abcdef";
    std::cout << '"';
    for (const auto character : string) {
        const auto byte = static_cast<unsigned char>(character);
        if (character == '"' || character == '\\') {
            std::cout << '\\' << character;
        } else if (byte < 32) {
            std::cout << "\\u00" << hex[byte >> 4] << hex[byte & 0xf];
        } else {
            std::cout << character;
        }
    }
    std::cout << '"';
}

void write_file_json(const NtfsDeletedFile& file)
{
    std::cout << "{\"record\":" << file.record_id << ",\"sequence\":" << file.sequence
              << ",\"size\":" << file.size << ",\"status\":";
    write_json_string(status_text(file.status));
    std::cout << ",\"name\":";
    write_json_string(file.name);
    std::cout << ",\"path\":";
    write_json_string(file.path);
    std::cout << ",\"detail\":";
    write_json_string(file.detail);
    std::cout << '}';
}

void write_scan(NtfsVolume& volume, Region region, bool json)
{
    if (json) {
        std::cout << "{\"filesystem\":\"NTFS\",\"offset\":" << region.offset << ",\"files\":[";
    } else {
        std::cout << "Record\tSize\tStatus\tName\tPath\tDetail\n";
    }

    bool first = true;
    const auto summary = volume.scan_deleted([&](const NtfsDeletedFile& file) {
        check_cancelled();
        if (json) {
            std::cout << (first ? "\n  " : ",\n  ");
            write_file_json(file);
            first = false;
        } else {
            std::cout << file.record_id << '\t' << file.size << '\t' << status_text(file.status) << '\t'
                      << safe_text(file.name) << '\t' << safe_text(file.path) << '\t' << safe_text(file.detail) << '\n';
        }
        if (!std::cout) {
            throw std::runtime_error("Could not write scan results to standard output.");
        }
        return true;
    });

    if (json) {
        std::cout << "\n],\"summary\":{\"scanned\":" << summary.scanned
                  << ",\"deleted\":" << summary.deleted << ",\"unreadable\":" << summary.unreadable
                  << "},\"warnings\":[";
        bool first_warning = true;
        for (const auto& warning : volume.diagnostics()) {
            if (!first_warning) {
                std::cout << ',';
            }
            write_json_string(warning);
            first_warning = false;
        }
        std::cout << "]}\n";
    } else {
        std::cout << "MFT records examined: " << summary.scanned << "\nDeleted files: " << summary.deleted
                  << "\nUnreadable records: " << summary.unreadable << '\n';
    }
    if (summary.unreadable != 0) {
        std::cerr << "Warning: unreadable MFT records may make the results incomplete.\n";
    }
}

std::string hash_file(const std::filesystem::path& file)
{
    ImageReader reader(file);
    Sha256 hash;
    std::vector<std::byte> buffer(1024 * 1024);
    for (std::uint64_t offset = 0; offset < reader.size();) {
        check_cancelled();
        const auto length = static_cast<std::size_t>(std::min<std::uint64_t>(buffer.size(), reader.size() - offset));
        const auto chunk = std::span(buffer).first(length);
        reader.read(offset, chunk);
        hash.update(chunk);
        offset += length;
    }
    check_cancelled();
    return hash.hex_digest();
}

void recover_file(NtfsVolume& volume, const Options& options)
{
    const auto file = volume.deleted_file(*options.record);
    if (file.status != NtfsRecoveryStatus::ready) {
        throw std::runtime_error("MFT record " + std::to_string(file.record_id) + " is "
                                 + std::string(status_text(file.status)) + ": " + file.detail);
    }
    const auto directory = ensure_existing_distinct_storage(*options.image, *options.destination);
    const auto name = safe_basename(file.name) ? file.name : "record-" + std::to_string(file.record_id) + ".bin";
    const auto destination = directory / utf8_path(name);
    check_cancelled();

    ExclusiveOutput output(destination);
    Sha256 expected;
    std::uint64_t written = 0;
    volume.read_file(file.record_id, [&](std::span<const std::byte> bytes) {
        check_cancelled();
        if (bytes.size() > file.size - written) {
            throw std::runtime_error("The extracted data exceeds the scanned file size.");
        }
        output.write(bytes);
        expected.update(bytes);
        written += bytes.size();
    });
    if (written != file.size) {
        throw std::runtime_error("The extracted data did not match the scanned file size.");
    }
    check_cancelled();
    output.finish();

    // The source image has no pre-deletion checksum. Compare the written file to the extracted stream.
    const auto digest = hash_file(destination);
    if (digest != expected.hex_digest()) {
        throw std::runtime_error("Readback SHA-256 mismatch. Output retained for inspection: " + name);
    }
    const auto path = destination.u8string();
    std::cout << "Output: " << safe_text(std::string(path.begin(), path.end())) << "\n"
              << "SHA-256: " << digest << "\n"
              << "Readback matches the extracted stream. Original file integrity is unknown.\n";
}

} // namespace

bool is_ntfs_command(std::string_view command)
{
    return command == "scan" || command == "report" || command == "recover" || command == "verify";
}

void print_ntfs_help(std::string_view command)
{
    if (command == "verify") {
        std::cout << "Usage: recovery verify --file PATH --sha256 HEX\n"
                     "Compare the file's SHA-256 with a trusted 64-digit digest.\n";
        return;
    }
    std::cout << "Usage: recovery " << command
              << " --image PATH [--sector-size 512|4096] [--partition NUMBER | --offset BYTES]";
    if (command == "recover") {
        std::cout << " --record NUMBER --destination DIR\n"
                     "Extract a deleted NTFS file to an existing directory on different storage.\n";
    } else if (command == "report") {
        std::cout << "\nPrint deleted NTFS files and scan totals as JSON.\n";
    } else {
        std::cout << "\nList deleted NTFS files and their eligibility for extraction.\n";
    }
}

int run_ntfs_command(std::string_view command, std::span<const std::string> arguments)
{
    const auto options = parse_options(arguments, command);
    check_cancelled();
    if (command == "verify") {
        const auto digest = hash_file(*options.file);
        std::cout << "SHA-256: " << digest << '\n';
        if (digest != *options.digest) {
            std::cerr << "Error: SHA-256 does not match the supplied digest.\n";
            return 1;
        }
        std::cout << "SHA-256 matches the supplied digest.\n";
        return 0;
    }

    CancellableReader reader(std::make_unique<ImageReader>(*options.image, options.sector.value_or(512)));
    const auto region = volume_region(reader, options);
    NtfsVolume ntfs(reader, region.offset, region.length);
    for (const auto& warning : ntfs.diagnostics()) {
        std::cerr << "Warning: " << safe_text(warning) << '\n';
    }
    if (command == "recover") {
        recover_file(ntfs, options);
    } else {
        write_scan(ntfs, region, command == "report");
    }
    return 0;
}

} // namespace recovery::cli
