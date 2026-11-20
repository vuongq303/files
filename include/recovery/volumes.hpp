#pragma once

#include "recovery/reader.hpp"

#include <cstdint>
#include <filesystem>
#include <memory>
#include <optional>
#include <string>
#include <vector>

namespace recovery {

struct LogicalVolume {
    char drive;
    std::string label;
    std::string filesystem;
    std::optional<std::uint64_t> size;
    std::optional<std::uint64_t> free;
    std::string type;
};

struct LogicalVolumeSource {
    std::unique_ptr<Reader> reader;
    std::filesystem::path guid;
};

// Windows only. Metadata unavailable for a drive is reported as empty or unknown.
[[nodiscard]] std::vector<LogicalVolume> list_logical_volumes();

// Opens a mounted local volume read-only, pinned to the resolved volume GUID.
[[nodiscard]] LogicalVolumeSource open_logical_volume(char drive);

[[nodiscard]] std::filesystem::path ensure_distinct_from_volume(
    char drive, const std::filesystem::path& existing_directory);

// Uses the identity of the already-open source, independent of drive-letter assignment.
[[nodiscard]] std::filesystem::path ensure_distinct_from_volume(
    const LogicalVolumeSource& source, const std::filesystem::path& existing_directory);

} // namespace recovery
