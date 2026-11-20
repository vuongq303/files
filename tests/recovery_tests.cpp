#include "recovery/partitions.hpp"
#include "recovery/reader.hpp"

#include <algorithm>
#include <array>
#include <cstddef>
#include <cstdint>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <limits>
#include <optional>
#include <span>
#include <stdexcept>
#include <string>
#include <string_view>
#include <utility>
#include <vector>

#ifdef _WIN32
#include <windows.h>
#include <winioctl.h>
#endif

namespace {

using recovery::ImageReader;
using recovery::PartitionScheme;
using recovery::Reader;
using Bytes = std::span<std::byte>;
using ConstBytes = std::span<const std::byte>;
namespace fs = std::filesystem;

struct SparseFileUnsupported {};

void require(bool condition, std::string_view message)
{
    if (!condition) {
        throw std::runtime_error(std::string(message));
    }
}

template<class Exception, class Operation>
void require_error(Operation operation, std::string_view message)
{
    try {
        operation();
    } catch (const Exception&) {
        return;
    }
    throw std::runtime_error(std::string(message));
}

void put_le(Bytes bytes, std::size_t offset, std::uint64_t value, std::size_t width)
{
    for (std::size_t i = 0; i < width; ++i) {
        bytes[offset + i] = static_cast<std::byte>(value & 0xff);
        value >>= 8;
    }
}

void put_text(Bytes bytes, std::size_t offset, std::string_view text)
{
    std::ranges::copy(std::as_bytes(std::span(text)), bytes.subspan(offset).begin());
}

bool has_warning(const recovery::PartitionReport& report, std::string_view text)
{
    return std::ranges::any_of(report.warnings, [text](const std::string& warning) {
        return warning.find(text) != std::string::npos;
    });
}

void set_mbr_signature(Bytes bytes)
{
    put_le(bytes, 510, 0xaa55, 2);
}

void set_mbr_entry(Bytes sector, std::size_t index, std::uint8_t type,
                   std::uint32_t first, std::uint32_t count)
{
    const std::size_t entry = 446 + index * 16;
    sector[entry + 4] = static_cast<std::byte>(type);
    put_le(sector, entry + 8, first, 4);
    put_le(sector, entry + 12, count, 4);
}

std::uint32_t crc32(ConstBytes bytes)
{
    std::uint32_t result = 0xffffffffu;
    for (auto byte : bytes) {
        result ^= std::to_integer<std::uint32_t>(byte);
        for (int bit = 0; bit < 8; ++bit) {
            if ((result & 1) != 0) {
                result = (result >> 1) ^ 0xedb88320u;
            } else {
                result >>= 1;
            }
        }
    }
    return ~result;
}

constexpr std::size_t gpt_entry_bytes = 128 * 128;
constexpr std::size_t gpt_header_bytes = 92;

struct GptFixture {
    std::uint32_t sector_size;
    std::uint64_t sector_count;
    std::vector<std::byte> front;
    std::vector<std::byte> back;

    [[nodiscard]] std::uint64_t size() const { return sector_count * sector_size; }
    [[nodiscard]] std::uint64_t backup_offset() const { return size() - back.size(); }
};

void set_gpt_header(Bytes sector, std::uint64_t current, std::uint64_t alternate,
                    std::uint64_t first_usable, std::uint64_t last_usable,
                    std::uint64_t entries_lba, std::uint32_t entries_crc)
{
    put_text(sector, 0, "EFI PART");
    put_le(sector, 8, 0x00010000, 4);
    put_le(sector, 12, gpt_header_bytes, 4);
    put_le(sector, 24, current, 8);
    put_le(sector, 32, alternate, 8);
    put_le(sector, 40, first_usable, 8);
    put_le(sector, 48, last_usable, 8);
    put_le(sector, 56, 0x12345678, 4); // Disk GUID.
    put_le(sector, 72, entries_lba, 8);
    put_le(sector, 80, 128, 4);
    put_le(sector, 84, 128, 4);
    put_le(sector, 88, entries_crc, 4);
    put_le(sector, 16, crc32(sector.first(gpt_header_bytes)), 4);
}

GptFixture make_gpt(std::uint32_t sector_size, std::uint64_t sector_count = 256,
                    std::uint64_t first_lba = 40, std::uint64_t last_lba = 60)
{
    GptFixture fixture{
        sector_size,
        sector_count,
        std::vector<std::byte>(sector_size * 2 + gpt_entry_bytes),
        std::vector<std::byte>(gpt_entry_bytes + sector_size),
    };
    Bytes front(fixture.front);
    Bytes back(fixture.back);
    set_mbr_signature(front);
    const auto protective_count = std::min<std::uint64_t>(
        sector_count - 1, std::numeric_limits<std::uint32_t>::max());
    set_mbr_entry(front, 0, 0xee, 1, static_cast<std::uint32_t>(protective_count));

    auto entries = front.last(gpt_entry_bytes);
    // Microsoft Basic Data Partition GUID, stored using GPT's mixed byte order.
    put_le(entries, 0, 0x4433b9e5ebd0a0a2, 8);
    put_le(entries, 8, 0xc79926b7b668c087, 8);
    put_le(entries, 16, 0xd47a360c, 4); // Partition GUID.
    put_le(entries, 32, first_lba, 8);
    put_le(entries, 40, last_lba, 8);
    put_le(entries, 56, 0x0110, 2); // U+0110.
    put_le(entries, 58, 0xd83d, 2); // U+1F680, UTF-16 surrogate pair.
    put_le(entries, 60, 0xde80, 2);
    std::ranges::copy(entries, back.begin());

    const auto entries_crc = crc32(entries);
    const auto table_sectors = gpt_entry_bytes / sector_size;
    const auto first_usable = 2 + table_sectors;
    const auto backup_lba = sector_count - 1;
    const auto backup_entries = backup_lba - table_sectors;
    const auto last_usable = backup_entries - 1;
    set_gpt_header(front.subspan(sector_size, sector_size), 1, backup_lba, first_usable,
                   last_usable, 2, entries_crc);
    set_gpt_header(back.last(sector_size), backup_lba, 1, first_usable, last_usable,
                   backup_entries, entries_crc);
    return fixture;
}

std::vector<std::byte> make_mbr()
{
    std::vector<std::byte> disk(256 * 512);
    disk[0] = std::byte{0xeb};
    disk[511] = std::byte{0xaa};
    set_mbr_signature(disk);
    set_mbr_entry(disk, 0, 0x07, 8, 32);
    set_mbr_entry(disk, 2, 0x0c, 64, 20);
    return disk;
}

class FixtureReader final : public Reader {
public:
    explicit FixtureReader(ConstBytes bytes, std::uint32_t sector_size = 512)
        : size_(bytes.size()), sector_size_(sector_size), front_(bytes)
    {
    }

    explicit FixtureReader(const GptFixture& fixture)
        : size_(fixture.size()), sector_size_(fixture.sector_size), front_(fixture.front),
          back_(fixture.back), back_offset_(fixture.backup_offset())
    {
    }

    std::uint64_t size() const noexcept override { return size_; }
    std::uint32_t sector_size() const noexcept override { return sector_size_; }

    void read(std::uint64_t offset, Bytes output) override
    {
        if (offset > size_ || output.size() > size_ - offset) {
            attempted_out_of_bounds = true;
            throw std::out_of_range("parser read beyond the fixture");
        }
        if (failed_offset && *failed_offset >= offset && *failed_offset - offset < output.size()) {
            throw std::runtime_error("simulated disk read error");
        }
        highest_offset = std::max(highest_offset, offset);
        std::ranges::fill(output, std::byte{0});
        copy_overlap(front_, 0, output, offset);
        copy_overlap(back_, back_offset_, output, offset);
    }

    std::optional<std::uint64_t> failed_offset;
    std::uint64_t highest_offset = 0;
    bool attempted_out_of_bounds = false;

private:
    static void copy_overlap(ConstBytes source, std::uint64_t source_offset,
                             Bytes output, std::uint64_t output_offset)
    {
        auto begin = std::max(source_offset, output_offset);
        auto end = std::min(source_offset + source.size(), output_offset + output.size());
        if (begin < end) {
            std::ranges::copy(source.subspan(static_cast<std::size_t>(begin - source_offset),
                                            static_cast<std::size_t>(end - begin)),
                              output.subspan(static_cast<std::size_t>(begin - output_offset)).begin());
        }
    }

    std::uint64_t size_;
    std::uint32_t sector_size_;
    ConstBytes front_;
    ConstBytes back_;
    std::uint64_t back_offset_ = 0;
};

void write_file(const fs::path& path, ConstBytes bytes)
{
    std::ofstream file(path, std::ios::binary | std::ios::trunc);
    file.exceptions(std::ios::badbit | std::ios::failbit);
    file.write(reinterpret_cast<const char*>(bytes.data()), static_cast<std::streamsize>(bytes.size()));
    file.close();
}

std::vector<std::byte> materialize(const GptFixture& fixture)
{
    require(fixture.size() <= 2 * 1024 * 1024, "test image is too large to materialize");
    std::vector<std::byte> disk(static_cast<std::size_t>(fixture.size()));
    FixtureReader reader(fixture);
    reader.read(0, disk);
    return disk;
}

void test_image_readers()
{
    const auto directory = fs::path("image-reader-fixtures");
    fs::create_directories(directory);
    const auto image = directory / fs::path(u8"disk-\u0110.raw");
    std::vector<std::byte> content(4096 * 3 + 13);
    for (std::size_t i = 0; i < content.size(); ++i) {
        content[i] = static_cast<std::byte>(i % 251);
    }
    write_file(image, content);

    for (auto sector_size : {512u, 4096u}) {
        ImageReader reader(image, sector_size);
        require(reader.size() == content.size(), "RAW reader length excludes a trailing partial sector");
        require(reader.sector_size() == sector_size, "RAW reader reports the wrong sector size");
        std::array<std::byte, 61> output{};
        reader.read(4093, output);
        require(std::ranges::equal(output, ConstBytes(content).subspan(4093, output.size())),
                "RAW reader returned the wrong bytes");
        reader.read(content.size() - output.size(), output);
        require(std::ranges::equal(output, ConstBytes(content).last(output.size())),
                "RAW reader returned the wrong bytes at EOF");
        reader.read(content.size(), {});
        require_error<std::out_of_range>([&]() { reader.read(content.size() - 1, output); },
                                         "RAW reader permitted a read beyond EOF");
        require_error<std::out_of_range>([&]() {
            reader.read(std::numeric_limits<std::uint64_t>::max(), output);
        }, "RAW reader permitted an overflowing read offset");
    }
    require_error<std::invalid_argument>([&]() { ImageReader bad(image, 1024); },
                                         "RAW reader accepted an unsupported sector size");
    require_error<std::runtime_error>([&]() { ImageReader missing(directory / "missing.raw"); },
                                      "RAW reader accepted a missing image");
    require_error<std::invalid_argument>([&]() { ImageReader nonregular(directory); },
                                         "RAW reader accepted a directory");
    std::ifstream unchanged(image, std::ios::binary);
    std::vector<std::byte> actual(content.size());
    unchanged.read(reinterpret_cast<char*>(actual.data()), static_cast<std::streamsize>(actual.size()));
    require(unchanged && content == actual, "RAW input changed during reading");

#ifdef _WIN32
    auto absolute_image = fs::absolute(image).make_preferred().native();
    if (!absolute_image.starts_with(LR"(\\?\)")) {
        if (absolute_image.starts_with(LR"(\\)")) {
            absolute_image = LR"(\\?\UNC\)" + absolute_image.substr(2);
        } else {
            absolute_image = LR"(\\?\)" + absolute_image;
        }
    }
    ImageReader extended_reader(fs::path(absolute_image), 4096);
    std::array<std::byte, 13> tail{};
    extended_reader.read(content.size() - tail.size(), tail);
    require(std::ranges::equal(tail, ConstBytes(content).last(tail.size())),
            "RAW reader rejected or misread a Windows extended filesystem path");
#else
    // Reproduce an underlying short read after the reader has captured the file size.
    const auto truncated = directory / "short-read.raw";
    write_file(truncated, content);
    ImageReader reader(truncated);
    fs::resize_file(truncated, 1);
    std::array<std::byte, 16> output{};
    require_error<std::runtime_error>([&]() { reader.read(0, output); },
                                      "RAW reader did not detect a short read");
#endif
}

void test_image_large()
{
    constexpr std::uint64_t offset = (std::uint64_t{1} << 32) + 4096;
    const auto image = fs::path("large-sparse-fixture.raw");
    struct RemoveFixture {
        fs::path path;
        ~RemoveFixture()
        {
            std::error_code error;
            fs::remove(path, error);
        }
    } cleanup{image};
    {
#ifdef _WIN32
        const HANDLE handle = CreateFileW(image.c_str(), GENERIC_WRITE, 0, nullptr,
                                          CREATE_ALWAYS, FILE_ATTRIBUTE_NORMAL, nullptr);
        require(handle != INVALID_HANDLE_VALUE, "could not create sparse fixture");
        struct CloseFixture {
            HANDLE handle;
            ~CloseFixture() { CloseHandle(handle); }
        } close{handle};
        DWORD processed = 0;
        if (!DeviceIoControl(handle, FSCTL_SET_SPARSE, nullptr, 0, nullptr, 0, &processed, nullptr)) {
            const DWORD error = GetLastError();
            if (error == ERROR_INVALID_FUNCTION || error == ERROR_NOT_SUPPORTED) {
                throw SparseFileUnsupported{};
            }
            throw std::runtime_error("could not mark fixture sparse, Windows error " + std::to_string(error));
        }
        LARGE_INTEGER position{};
        position.QuadPart = static_cast<LONGLONG>(offset);
        require(SetFilePointerEx(handle, position, nullptr, FILE_BEGIN) &&
                    WriteFile(handle, "DATA", 4, &processed, nullptr) && processed == 4,
                "could not write the sparse fixture at a 64-bit offset");
#else
        std::ofstream file(image, std::ios::binary | std::ios::trunc);
        file.exceptions(std::ios::badbit | std::ios::failbit);
        file.seekp(static_cast<std::streamoff>(offset));
        file.write("DATA", 4);
        file.close();
#endif
    }
    ImageReader reader(image);
    require(reader.size() == offset + 4, "RAW reader truncated the 64-bit image size");
    std::array<std::byte, 4> output{};
    reader.read(offset, output);
    require(std::ranges::equal(output, std::as_bytes(std::span("DATA", 4))),
            "RAW reader truncated the 64-bit read offset");
}

void test_mbr()
{
    auto disk = make_mbr();
    FixtureReader reader(disk);
    const auto report = recovery::read_partitions(reader);
    require(report.scheme == PartitionScheme::mbr, "MBR not recognized");
    require(report.partitions.size() == 2, "wrong MBR partition count");
    const auto& first = report.partitions[0];
    require(first.number == 1 && first.type == "0x07" && first.first_lba == 8 && first.last_lba == 39,
            "incorrect first MBR partition");
    const auto& third = report.partitions[1];
    require(third.number == 3 && third.type == "0x0C" && third.first_lba == 64 && third.last_lba == 83,
            "incorrect third MBR partition");
}

void test_mbr_extended()
{
    auto disk = make_mbr();
    set_mbr_entry(disk, 3, 0x0f, 96, 128);
    auto first_ebr = Bytes(disk).subspan(96 * 512, 512);
    auto second_ebr = Bytes(disk).subspan(128 * 512, 512);
    set_mbr_signature(first_ebr);
    set_mbr_signature(second_ebr);
    set_mbr_entry(first_ebr, 0, 0x07, 1, 20);
    set_mbr_entry(first_ebr, 1, 0x0f, 32, 96);
    set_mbr_entry(second_ebr, 0, 0x0c, 2, 35);
    set_mbr_entry(second_ebr, 1, 0x0f, 32, 96); // Cycle to the second EBR.
    FixtureReader reader(disk);
    const auto report = recovery::read_partitions(reader);
    const auto logical = std::ranges::find(report.partitions, 5u, &recovery::Partition::number);
    const auto other = std::ranges::find(report.partitions, 6u, &recovery::Partition::number);
    require(logical != report.partitions.end() && logical->first_lba == 97 && logical->last_lba == 116,
            "first logical MBR partition incorrect");
    require(other != report.partitions.end() && other->first_lba == 130 && other->last_lba == 164,
            "second logical MBR partition incorrect");
    require(!report.warnings.empty(), "cyclic EBR link went undiagnosed");
}

void test_mbr_bounds()
{
    auto disk = make_mbr();
    set_mbr_entry(disk, 1, 0x07, 250, 50);
    set_mbr_entry(disk, 3, 0x07, 100, 10);
    disk[446 + 3 * 16] = std::byte{0x01}; // Invalid boot indicator.
    FixtureReader reader(disk);
    const auto report = recovery::read_partitions(reader);
    require(report.scheme == PartitionScheme::mbr && report.partitions.size() == 2,
            "an invalid MBR entry displaced valid entries or was accepted");
    require(has_warning(report, "MBR partition 2") && has_warning(report, "boot indicator"),
            "an invalid MBR entry went undiagnosed");

    FixtureReader truncated(ConstBytes(disk).first(511));
    const auto short_report = recovery::read_partitions(truncated);
    require(short_report.scheme == PartitionScheme::none && short_report.partitions.empty(),
            "partial MBR incorrectly recognized");
    require(!truncated.attempted_out_of_bounds, "parser attempted to read a partial MBR sector");
}

void test_volume_boot_records()
{
    auto ntfs = make_mbr();
    ntfs[2] = std::byte{0x90};
    put_text(ntfs, 3, "NTFS    ");
    put_le(ntfs, 11, 512, 2);
    put_le(ntfs, 13, 8, 1);
    put_le(ntfs, 40, 255, 8);
    FixtureReader ntfs_reader(ntfs);
    auto report = recovery::read_partitions(ntfs_reader);
    require(report.scheme == PartitionScheme::none && report.partitions.empty() &&
                has_warning(report, "NTFS volume boot sector"),
            "NTFS volume boot sector with MBR-looking bytes was misclassified");

    auto fat32 = make_mbr();
    fat32[2] = std::byte{0x90};
    put_text(fat32, 82, "FAT32   ");
    put_le(fat32, 11, 512, 2);
    put_le(fat32, 13, 8, 1);
    put_le(fat32, 14, 32, 2);
    put_le(fat32, 16, 2, 1);
    put_le(fat32, 32, 262144, 4);
    put_le(fat32, 36, 256, 4);
    put_le(fat32, 44, 2, 4);
    FixtureReader fat32_reader(fat32);
    report = recovery::read_partitions(fat32_reader);
    require(report.scheme == PartitionScheme::none && report.partitions.empty() &&
                has_warning(report, "FAT32 volume boot sector"),
            "FAT32 volume boot sector with MBR-looking bytes was misclassified");

    auto exfat = make_mbr();
    exfat[2] = std::byte{0x90};
    put_text(exfat, 3, "EXFAT   ");
    put_le(exfat, 72, 32, 8);
    put_le(exfat, 108, 12, 1);
    FixtureReader exfat_reader(exfat, 4096);
    report = recovery::read_partitions(exfat_reader);
    require(report.scheme == PartitionScheme::none && report.partitions.empty() &&
                has_warning(report, "exFAT volume boot sector"),
            "4 KiB exFAT volume boot sector with MBR-looking bytes was misclassified");
}

void check_gpt(const recovery::PartitionReport& report, std::uint64_t first = 40, std::uint64_t last = 60)
{
    require(report.scheme == PartitionScheme::gpt, "GPT not recognized");
    require(report.partitions.size() == 1, "wrong GPT partition count");
    const auto& partition = report.partitions.front();
    require(partition.number == 1 && partition.first_lba == first && partition.last_lba == last,
            "incorrect GPT partition extent");
    require(partition.type == "EBD0A0A2-B9E5-4433-87C0-68B6B72699C7", "GPT type GUID decoded incorrectly");
    require(partition.name == "\xc4\x90\xf0\x9f\x9a\x80", "GPT partition name decoded incorrectly");
}

void test_gpt()
{
    for (auto sector_size : {512u, 4096u}) {
        auto disk = make_gpt(sector_size);
        FixtureReader reader(disk);
        const auto report = recovery::read_partitions(reader);
        check_gpt(report);
        require(report.warnings.empty(), "healthy GPT produced a warning");
    }
}

void test_gpt_backup()
{
    auto damage_header = make_gpt(512);
    damage_header.front[512 + 16] ^= std::byte{1};
    FixtureReader reader(damage_header);
    const auto fallback = recovery::read_partitions(reader);
    check_gpt(fallback);
    require(has_warning(fallback, "header CRC-32 mismatch") && has_warning(fallback, "Using backup GPT"),
            "primary GPT header checksum error went undiagnosed");

    auto damage_entries = make_gpt(4096);
    damage_entries.front[4096 * 2 + 56] ^= std::byte{1};
    FixtureReader reader2(damage_entries);
    const auto fallback2 = recovery::read_partitions(reader2);
    check_gpt(fallback2);
    require(has_warning(fallback2, "entry array CRC-32 mismatch") && has_warning(fallback2, "Using backup GPT"),
            "primary GPT entry checksum error went undiagnosed");
}

void test_gpt_invalid()
{
    auto disk = make_gpt(512);
    disk.front[512 + 16] ^= std::byte{1};
    disk.back[gpt_entry_bytes + 16] ^= std::byte{1};
    FixtureReader reader(disk);
    const auto report = recovery::read_partitions(reader);
    require(report.scheme != PartitionScheme::gpt && report.partitions.empty(),
            "GPT with two invalid header CRCs was trusted or protective MBR became a data partition");
    require(!report.warnings.empty(), "unusable GPT went undiagnosed");

    auto invalid_extent = make_gpt(512, 256, 40, 260);
    FixtureReader extent_reader(invalid_extent);
    const auto invalid_report = recovery::read_partitions(extent_reader);
    require(invalid_report.partitions.empty(), "GPT entry outside the usable LBA range was accepted");
    require(!invalid_report.warnings.empty(), "invalid GPT entry went undiagnosed");
}

void test_gpt_truncated()
{
    const auto disk = materialize(make_gpt(512));
    FixtureReader truncated(ConstBytes(disk).first(80 * 512 + 7));
    const auto supported = recovery::read_partitions(truncated);
    check_gpt(supported);
    require(!supported.warnings.empty(), "missing backup GPT went undiagnosed");

    FixtureReader shorter(ConstBytes(disk).first(50 * 512));
    const auto outside_source = recovery::read_partitions(shorter);
    require(outside_source.partitions.empty(), "GPT exposed an entry beyond the truncated image");
    require(!outside_source.warnings.empty(), "truncated GPT entry went undiagnosed");

    FixtureReader missing_table(ConstBytes(disk).first(3 * 512));
    const auto incomplete_table = recovery::read_partitions(missing_table);
    require(incomplete_table.scheme != PartitionScheme::gpt && incomplete_table.partitions.empty(),
            "GPT with truncated entry table was recognized");
    require(!truncated.attempted_out_of_bounds && !shorter.attempted_out_of_bounds &&
                !missing_table.attempted_out_of_bounds,
            "parser attempted to read past the end of a truncated GPT image");
}

void test_gpt_large()
{
    constexpr std::uint64_t first_lba = (std::uint64_t{1} << 32) + 100;
    auto disk = make_gpt(4096, first_lba + 256, first_lba, first_lba + 19);
    disk.front[4096 + 16] ^= std::byte{1};
    FixtureReader reader(disk);
    check_gpt(recovery::read_partitions(reader), first_lba, first_lba + 19);
    require(reader.highest_offset == disk.size() - disk.sector_size,
            "backup GPT was not read using the full 64-bit offset");
}

void test_read_error()
{
    auto disk = make_gpt(512);
    FixtureReader reader(disk);
    reader.failed_offset = 512;
    const auto report = recovery::read_partitions(reader);
    check_gpt(report);
    require(has_warning(report, "simulated disk read error") && has_warning(report, "Using backup GPT"),
            "simulated primary GPT read error went undiagnosed");
}

void write_cli_fixtures(const fs::path& directory)
{
    fs::create_directories(directory);
    write_file(directory / "mbr.raw", make_mbr());
    write_file(directory / "gpt4k.raw", materialize(make_gpt(4096)));
    const auto truncated = materialize(make_gpt(512));
    write_file(directory / "truncated.raw", ConstBytes(truncated).first(3 * 512));
}

} // namespace

int main(int argc, char* argv[])
{
    try {
        if (argc == 2 && std::string_view(argv[1]) == "fixtures") {
            write_cli_fixtures("cli-fixtures");
            return 0;
        }
        require(argc == 2, "expected a test case name");
        const std::array tests{
            std::pair{"image_readers", &test_image_readers},
            std::pair{"image_large", &test_image_large},
            std::pair{"mbr", &test_mbr},
            std::pair{"mbr_extended", &test_mbr_extended},
            std::pair{"mbr_bounds", &test_mbr_bounds},
            std::pair{"volume_boot_records", &test_volume_boot_records},
            std::pair{"gpt", &test_gpt},
            std::pair{"gpt_backup", &test_gpt_backup},
            std::pair{"gpt_invalid", &test_gpt_invalid},
            std::pair{"gpt_truncated", &test_gpt_truncated},
            std::pair{"gpt_large", &test_gpt_large},
            std::pair{"read_error", &test_read_error},
        };
        const std::string_view name(argv[1]);
        for (const auto& [test_name, run] : tests) {
            if (name == test_name) {
                run();
                return 0;
            }
        }
        throw std::invalid_argument("unknown test case");
    } catch (const SparseFileUnsupported&) {
        std::cout << "The test filesystem does not support sparse files.\n";
        return 77;
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n';
        return 1;
    }
}
