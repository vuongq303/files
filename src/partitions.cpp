#include "recovery/partitions.hpp"

#include "recovery/reader.hpp"

#include <algorithm>
#include <array>
#include <cstddef>
#include <span>
#include <stdexcept>
#include <string_view>
#include <utility>

namespace recovery {
namespace {

using Bytes = std::span<const std::byte>;
using Lba = std::uint64_t;

constexpr std::size_t mbr_entries = 446;
constexpr std::size_t mbr_entry_size = 16;
constexpr std::uint8_t protective_type = 0xEE;
constexpr std::uint32_t gpt_entry_limit = 65'536;
constexpr std::uint64_t gpt_table_limit = 16 * 1024 * 1024;
constexpr std::size_t ebr_limit = 1024;
constexpr char hex_digits[] = "0123456789ABCDEF";

std::uint8_t byte(Bytes bytes, std::size_t offset) {
    return std::to_integer<std::uint8_t>(bytes[offset]);
}

template <typename Integer>
Integer little_endian(Bytes bytes, std::size_t offset) {
    std::uint64_t value = 0;
    for (std::size_t index = 0; index < sizeof(Integer); ++index) {
        value |= std::uint64_t{byte(bytes, offset + index)} << (8 * index);
    }
    return static_cast<Integer>(value);
}

bool all_zero(Bytes bytes) {
    return std::ranges::all_of(bytes, [](std::byte value) { return value == std::byte{}; });
}

std::vector<std::byte> read_sector(Reader& reader, Lba lba) {
    std::vector<std::byte> buffer(reader.sector_size());
    reader.read(lba * reader.sector_size(), buffer);
    return buffer;
}

bool has_mbr_signature(Bytes sector) {
    return sector.size() >= 512 && byte(sector, 510) == 0x55 && byte(sector, 511) == 0xAA;
}

bool ascii_at(Bytes sector, std::size_t offset, std::string_view text) {
    return std::ranges::equal(sector.subspan(offset, text.size()), text,
                              [](std::byte left, char right) {
                                  return std::to_integer<unsigned char>(left) == static_cast<unsigned char>(right);
                              });
}

std::string_view volume_boot_sector(Bytes sector) {
    if (!has_mbr_signature(sector)) {
        return {};
    }
    const auto jump = byte(sector, 0);
    if (jump != 0xE9 && (jump != 0xEB || byte(sector, 2) != 0x90)) {
        return {};
    }
    if (ascii_at(sector, 3, "EXFAT   ") && all_zero(sector.subspan(11, 53)) &&
        byte(sector, 108) == (sector.size() == 512 ? 9 : 12) &&
        little_endian<std::uint64_t>(sector, 72) != 0) {
        return "exFAT";
    }
    if (little_endian<std::uint16_t>(sector, 11) != sector.size() || byte(sector, 13) == 0 ||
        little_endian<std::uint16_t>(sector, 17) != 0 ||
        little_endian<std::uint16_t>(sector, 19) != 0 ||
        little_endian<std::uint16_t>(sector, 22) != 0) {
        return {};
    }
    if (ascii_at(sector, 3, "NTFS    ") && all_zero(sector.subspan(14, 3)) &&
        little_endian<std::uint32_t>(sector, 32) == 0 &&
        little_endian<std::uint64_t>(sector, 40) != 0) {
        return "NTFS";
    }
    if (ascii_at(sector, 82, "FAT32   ") && little_endian<std::uint16_t>(sector, 14) != 0 &&
        (byte(sector, 16) == 1 || byte(sector, 16) == 2) &&
        little_endian<std::uint32_t>(sector, 32) != 0 && little_endian<std::uint32_t>(sector, 36) != 0 &&
        little_endian<std::uint32_t>(sector, 44) >= 2) {
        return "FAT32";
    }
    return {};
}

struct MbrEntry {
    std::uint8_t status;
    std::uint8_t type;
    std::uint32_t start;
    std::uint32_t length;

    bool valid_status() const { return status == 0 || status == 0x80; }
};

MbrEntry mbr_entry(Bytes sector, std::size_t index) {
    const std::size_t offset = mbr_entries + index * mbr_entry_size;
    return {byte(sector, offset), byte(sector, offset + 4), little_endian<std::uint32_t>(sector, offset + 8),
            little_endian<std::uint32_t>(sector, offset + 12)};
}

bool is_extended(std::uint8_t type) {
    return type == 0x05 || type == 0x0F || type == 0x85;
}

std::string mbr_type(std::uint8_t type) {
    std::string text = "0x";
    text += hex_digits[type >> 4];
    text += hex_digits[type & 15];
    return text;
}

bool range_fits(Lba start, Lba count, Lba end) {
    return count != 0 && start < end && count <= end - start;
}

void read_extended(Reader& reader, const MbrEntry& container, std::uint32_t& number,
                   PartitionReport& report) {
    const Lba base = container.start;
    const Lba end = base + container.length;
    Lba ebr = base;
    std::vector<Lba> seen;
    while (seen.size() < ebr_limit) {
        if (std::ranges::find(seen, ebr) != seen.end()) {
            report.warnings.emplace_back("Cycle in extended MBR partition chain");
            return;
        }
        seen.push_back(ebr);

        std::vector<std::byte> sector;
        try {
            sector = read_sector(reader, ebr);
        } catch (const std::runtime_error& error) {
            report.warnings.emplace_back("Cannot read EBR at LBA " + std::to_string(ebr) +
                                         ": " + error.what());
            return;
        }
        if (!has_mbr_signature(sector)) {
            report.warnings.emplace_back("Invalid EBR signature at LBA " + std::to_string(ebr));
            return;
        }

        const MbrEntry data = mbr_entry(sector, 0);
        if (data.type != 0) {
            const Lba first = ebr + data.start;
            if (!data.valid_status() || data.start == 0 || is_extended(data.type) || data.type == protective_type ||
                !range_fits(first, data.length, end)) {
                report.warnings.emplace_back("Invalid logical MBR partition " + std::to_string(number));
            } else {
                report.partitions.push_back({number, first, first + data.length - 1,
                                             mbr_type(data.type), {}});
            }
            ++number;
        }

        const MbrEntry link = mbr_entry(sector, 1);
        if (link.type == 0) {
            return;
        }
        // The link is relative to the container, while the data extent was relative to this EBR.
        const Lba next = base + link.start;
        if (!link.valid_status() || !is_extended(link.type) || !range_fits(next, link.length, end)) {
            report.warnings.emplace_back("Invalid link in the extended MBR partition chain");
            return;
        }
        ebr = next;
    }
    report.warnings.emplace_back("Extended MBR partition chain exceeds the 1024-link limit");
}

void read_mbr(Reader& reader, Bytes sector, Lba sector_count, PartitionReport& report) {
    if (!has_mbr_signature(sector)) {
        return;
    }
    std::uint32_t logical_number = 5;
    bool saw_protective = false;
    bool saw_data = false;
    for (std::size_t index = 0; index < 4; ++index) {
        const auto number = static_cast<std::uint32_t>(index + 1);
        const MbrEntry entry = mbr_entry(sector, index);
        if (entry.type == 0) {
            continue;
        }
        if (entry.type == protective_type) {
            saw_protective = true;
            continue;
        }
        saw_data = true;
        if (!entry.valid_status()) {
            report.warnings.emplace_back("Invalid boot indicator of MBR partition " + std::to_string(number));
        } else if (entry.start == 0 || !range_fits(entry.start, entry.length, sector_count)) {
            report.warnings.emplace_back("Invalid extent of MBR partition " + std::to_string(number));
        } else if (is_extended(entry.type)) {
            read_extended(reader, entry, logical_number, report);
        } else {
            const Lba last = Lba{entry.start} + entry.length - 1;
            report.partitions.push_back({number, entry.start, last, mbr_type(entry.type), {}});
        }
    }
    if (!saw_protective || saw_data) {
        report.scheme = PartitionScheme::mbr;
    }
}

constexpr std::array<std::uint32_t, 256> make_crc_table() {
    std::array<std::uint32_t, 256> table{};
    for (std::uint32_t index = 0; index < table.size(); ++index) {
        std::uint32_t value = index;
        for (int bit = 0; bit < 8; ++bit) {
            value = (value >> 1) ^ ((value & 1) != 0 ? 0xEDB88320U : 0U);
        }
        table[index] = value;
    }
    return table;
}

std::uint32_t crc32(Bytes bytes) {
    constexpr auto table = make_crc_table();
    std::uint32_t value = 0xFFFFFFFFU;
    for (std::byte octet : bytes) {
        value = table[(value ^ std::to_integer<std::uint8_t>(octet)) & 0xFF] ^ (value >> 8);
    }
    return value ^ 0xFFFFFFFFU;
}

std::string guid(Bytes bytes) {
    constexpr std::array<std::size_t, 16> order{3, 2, 1, 0, 5, 4, 7, 6, 8, 9, 10, 11, 12, 13, 14, 15};
    std::string text;
    text.reserve(36);
    for (std::size_t index = 0; index < order.size(); ++index) {
        if (index == 4 || index == 6 || index == 8 || index == 10) {
            text += '-';
        }
        const auto value = byte(bytes, order[index]);
        text += hex_digits[value >> 4];
        text += hex_digits[value & 15];
    }
    return text;
}

void append_utf8(std::string& text, std::uint32_t code) {
    if (code < 0x80) {
        text += static_cast<char>(code);
    } else if (code < 0x800) {
        text += static_cast<char>(0xC0 | (code >> 6));
        text += static_cast<char>(0x80 | (code & 0x3F));
    } else if (code < 0x10000) {
        text += static_cast<char>(0xE0 | (code >> 12));
        text += static_cast<char>(0x80 | ((code >> 6) & 0x3F));
        text += static_cast<char>(0x80 | (code & 0x3F));
    } else {
        text += static_cast<char>(0xF0 | (code >> 18));
        text += static_cast<char>(0x80 | ((code >> 12) & 0x3F));
        text += static_cast<char>(0x80 | ((code >> 6) & 0x3F));
        text += static_cast<char>(0x80 | (code & 0x3F));
    }
}

std::string gpt_name(Bytes utf16) {
    std::string text;
    for (std::size_t offset = 0; offset < utf16.size(); offset += 2) {
        std::uint32_t code = little_endian<std::uint16_t>(utf16, offset);
        if (code == 0) {
            break;
        }
        if (code >= 0xD800 && code <= 0xDBFF) {
            if (offset + 2 < utf16.size()) {
                const std::uint32_t second = little_endian<std::uint16_t>(utf16, offset + 2);
                if (second >= 0xDC00 && second <= 0xDFFF) {
                    code = 0x10000 + ((code - 0xD800) << 10) + (second - 0xDC00);
                    offset += 2;
                }
            }
        }
        if (code >= 0xD800 && code <= 0xDFFF) {
            code = 0xFFFD;
        }
        append_utf8(text, code);
    }
    return text;
}

struct GptCopy {
    bool signature = false;
    bool valid = false;
    bool read_failed = false;
    std::string error;
    Lba alternate = 0;
    Lba first_usable = 0;
    Lba last_usable = 0;
    std::string disk_guid;
    std::uint32_t entry_count = 0;
    std::uint32_t entry_size = 0;
    std::uint32_t table_crc = 0;
    std::vector<Partition> partitions;
    std::vector<std::string> warnings;
};

void parse_gpt_entries(GptCopy& copy, Bytes table, Lba sector_count) {
    for (std::uint32_t index = 0; index < copy.entry_count; ++index) {
        const auto offset = static_cast<std::size_t>(index) * copy.entry_size;
        const auto entry = table.subspan(offset, copy.entry_size);
        const auto type = entry.first(16);
        if (all_zero(type)) {
            continue;
        }
        const Lba first = little_endian<Lba>(entry, 32);
        const Lba last = little_endian<Lba>(entry, 40);
        if (first < copy.first_usable || last > copy.last_usable || first > last ||
            last >= sector_count || all_zero(entry.subspan(16, 16))) {
            copy.warnings.emplace_back("Invalid or unavailable extent or identifier of GPT partition " +
                                       std::to_string(index + 1));
            continue;
        }
        copy.partitions.push_back({index + 1, first, last, guid(type), gpt_name(entry.subspan(56, 72))});
    }
}

void parse_gpt(Reader& reader, Lba location, Lba sector_count, bool primary, GptCopy& copy) {
    auto header = read_sector(reader, location);
    copy.signature = ascii_at(header, 0, "EFI PART");
    if (!copy.signature) {
        copy.error = "signature missing";
        return;
    }

    const auto header_size = little_endian<std::uint32_t>(header, 12);
    if (header_size < 92 || header_size > header.size() ||
        little_endian<std::uint32_t>(header, 8) != 0x00010000 ||
        little_endian<std::uint32_t>(header, 20) != 0) {
        copy.error = "invalid header size, revision, or reserved field";
        return;
    }
    const auto header_crc = little_endian<std::uint32_t>(header, 16);
    std::fill_n(header.begin() + 16, 4, std::byte{});
    if (crc32(Bytes{header}.first(header_size)) != header_crc) {
        copy.error = "header CRC-32 mismatch";
        return;
    }

    const Lba current = little_endian<Lba>(header, 24);
    copy.alternate = little_endian<Lba>(header, 32);
    copy.first_usable = little_endian<Lba>(header, 40);
    copy.last_usable = little_endian<Lba>(header, 48);
    const auto disk_id = Bytes{header}.subspan(56, 16);
    const Lba disk_last = primary ? copy.alternate : current;
    if (current != location || (primary ? copy.alternate <= location : copy.alternate != 1) ||
        copy.first_usable <= 1 || copy.first_usable > copy.last_usable ||
        copy.last_usable >= disk_last || all_zero(disk_id)) {
        copy.error = "invalid header locations, usable range, or disk identifier";
        return;
    }
    copy.disk_guid = guid(disk_id);

    const Lba table_lba = little_endian<Lba>(header, 72);
    copy.entry_count = little_endian<std::uint32_t>(header, 80);
    copy.entry_size = little_endian<std::uint32_t>(header, 84);
    copy.table_crc = little_endian<std::uint32_t>(header, 88);
    const auto table_size = std::uint64_t{copy.entry_count} * copy.entry_size;
    if (copy.entry_count == 0 || copy.entry_count > gpt_entry_limit || copy.entry_size < 128 ||
        (copy.entry_size & (copy.entry_size - 1)) != 0 || table_size > gpt_table_limit) {
        copy.error = "invalid GPT entry dimensions or table exceeds supported limits";
        return;
    }

    const Lba table_sectors = (table_size + reader.sector_size() - 1) / reader.sector_size();
    const Lba table_start_min = primary ? 2 : copy.last_usable + 1;
    const Lba table_end_limit = primary ? copy.first_usable : location;
    if (table_lba < table_start_min || !range_fits(table_lba, table_sectors, table_end_limit) ||
        !range_fits(table_lba, table_sectors, sector_count)) {
        copy.error = "entry array lies outside the permitted or readable sectors";
        return;
    }

    std::vector<std::byte> storage(static_cast<std::size_t>(table_sectors * reader.sector_size()));
    reader.read(table_lba * reader.sector_size(), storage);
    const auto table = Bytes{storage}.first(static_cast<std::size_t>(table_size));
    if (crc32(table) != copy.table_crc) {
        copy.error = "entry array CRC-32 mismatch";
        return;
    }
    copy.valid = true;
    parse_gpt_entries(copy, table, sector_count);
}

GptCopy read_gpt(Reader& reader, Lba lba, Lba sector_count, bool primary) {
    GptCopy copy;
    try {
        parse_gpt(reader, lba, sector_count, primary, copy);
    } catch (const std::runtime_error& error) {
        copy.read_failed = true;
        copy.error = "read failed at or near LBA " + std::to_string(lba) + ": " + error.what();
    }
    return copy;
}

bool gpt_copies_agree(const GptCopy& primary, const GptCopy& backup, Lba backup_lba) {
    return primary.alternate == backup_lba && primary.first_usable == backup.first_usable &&
           primary.last_usable == backup.last_usable && primary.disk_guid == backup.disk_guid &&
           primary.entry_count == backup.entry_count && primary.entry_size == backup.entry_size &&
           primary.table_crc == backup.table_crc;
}

void check_overlap(PartitionReport& report) {
    std::vector<std::pair<Lba, Lba>> ranges;
    ranges.reserve(report.partitions.size());
    for (const auto& partition : report.partitions) {
        ranges.emplace_back(partition.first_lba, partition.last_lba);
    }
    std::ranges::sort(ranges);
    for (std::size_t index = 1; index < ranges.size(); ++index) {
        if (ranges[index].first <= ranges[index - 1].second) {
            report.warnings.emplace_back("Partition extents overlap");
            return;
        }
    }
}

}  // namespace

PartitionReport read_partitions(Reader& reader) {
    const auto sector_size = reader.sector_size();
    if (sector_size != 512 && sector_size != 4096) {
        throw std::invalid_argument("Partition parsing requires a logical sector size of 512 or 4096 bytes");
    }

    PartitionReport report;
    const Lba sector_count = reader.size() / sector_size;
    if (sector_count == 0) {
        report.warnings.emplace_back("Source is smaller than one logical sector");
        return report;
    }
    if (reader.size() % sector_size != 0) {
        report.warnings.emplace_back("Trailing partial sector ignored");
    }

    std::vector<std::byte> mbr;
    std::string mbr_error;
    try {
        mbr = read_sector(reader, 0);
    } catch (const std::runtime_error& error) {
        mbr_error = std::string{"Cannot read LBA 0: "} + error.what();
    }
    const auto volume = volume_boot_sector(mbr);
    bool protective = false;
    if (volume.empty() && has_mbr_signature(mbr)) {
        for (std::size_t index = 0; index < 4; ++index) {
            protective |= mbr_entry(mbr, index).type == protective_type;
        }
    }

    GptCopy primary;
    primary.error = "sector unavailable";
    if (sector_count >= 2) {
        primary = read_gpt(reader, 1, sector_count, true);
    }
    GptCopy backup;
    backup.error = "sector unavailable";
    Lba backup_lba = sector_count - 1;
    if (sector_count >= 3) {
        backup = read_gpt(reader, backup_lba, sector_count, false);
    }
    if (primary.valid && primary.alternate != backup_lba) {
        report.warnings.emplace_back("Primary GPT declares a different disk length from the source");
        if (!backup.valid && primary.alternate < sector_count) {
            backup_lba = primary.alternate;
            backup = read_gpt(reader, backup_lba, sector_count, false);
        }
    }

    const bool saw_gpt = protective || primary.signature || backup.signature;
    if (!primary.valid && (saw_gpt || primary.read_failed)) {
        report.warnings.emplace_back("Primary GPT: " + primary.error);
    }
    if (!backup.valid && (saw_gpt || backup.read_failed)) {
        report.warnings.emplace_back("Backup GPT: " + backup.error);
    }
    if (primary.valid || backup.valid) {
        report.scheme = PartitionScheme::gpt;
        if (!mbr_error.empty()) {
            report.warnings.push_back(std::move(mbr_error));
        } else if (!protective) {
            report.warnings.emplace_back("Valid GPT found without a protective MBR entry");
        }
        if (!primary.valid) {
            report.warnings.emplace_back("Using backup GPT");
        } else if (backup.valid && !gpt_copies_agree(primary, backup, backup_lba)) {
            report.warnings.emplace_back("GPT copies disagree. Using primary GPT");
        }
        auto& selected = primary.valid ? primary : backup;
        report.partitions = std::move(selected.partitions);
        for (auto& warning : selected.warnings) {
            report.warnings.push_back(std::move(warning));
        }
    } else {
        if (!mbr_error.empty()) {
            throw std::runtime_error(mbr_error);
        }
        if (!volume.empty()) {
            report.warnings.emplace_back("LBA 0 contains a " + std::string(volume) + " volume boot sector");
        } else {
            read_mbr(reader, mbr, sector_count, report);
        }
    }
    check_overlap(report);
    return report;
}

}  // namespace recovery
