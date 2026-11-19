#pragma once

#include "recovery/reader.hpp"

#include <cstdint>
#include <memory>
#include <optional>
#include <string>
#include <vector>

namespace recovery {

struct PhysicalDisk {
    std::uint32_t number;
    std::optional<std::uint64_t> size;
    std::optional<std::uint32_t> sector_size;
};

struct DiskInventory {
    std::vector<PhysicalDisk> disks;
    std::vector<std::string> diagnostics;
};

// Enumerates currently present disk devices. Some disks may expose only their number
// when their media is unavailable or the storage driver denies geometry queries.
DiskInventory list_physical_disks();

// On Windows, opens PhysicalDrive<number> with GENERIC_READ and OPEN_EXISTING.
std::unique_ptr<Reader> open_physical_disk(std::uint32_t number);

}  // namespace recovery
