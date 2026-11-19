#pragma once

#include <cstdint>
#include <string>
#include <vector>

namespace recovery {

class Reader;

enum class PartitionScheme { none, mbr, gpt };

struct Partition {
    std::uint32_t number;
    std::uint64_t first_lba;
    std::uint64_t last_lba;
    std::string type;
    std::string name;
};

struct PartitionReport {
    PartitionScheme scheme = PartitionScheme::none;
    std::vector<Partition> partitions;
    std::vector<std::string> warnings;
};

// Parses existing tables from the logical sectors exposed by the reader.
[[nodiscard]] PartitionReport read_partitions(Reader& reader);

}  // namespace recovery
