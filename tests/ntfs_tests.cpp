#include "recovery/ntfs.hpp"
#include "recovery/reader.hpp"
#include "recovery/session_recovery.hpp"

#include <algorithm>
#include <array>
#include <cstddef>
#include <cstdint>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <iterator>
#include <map>
#include <optional>
#include <span>
#include <stdexcept>
#include <string>
#include <string_view>
#include <vector>

namespace {
namespace fs = std::filesystem;
using Bytes = std::span<std::byte>;
using ConstBytes = std::span<const std::byte>;
using recovery::NtfsDeletedFile;
using recovery::NtfsRecoveryStatus;

constexpr std::size_t sector_bytes = 512;
constexpr std::size_t cluster_bytes = 4096;
constexpr std::size_t record_bytes = 1024;
constexpr std::size_t cluster_count = 128;
constexpr std::size_t volume_bytes = cluster_count * cluster_bytes;
constexpr std::size_t record_count = 40;
constexpr std::size_t reserved_record_count = 24;
constexpr std::size_t volume_offset = 64 * sector_bytes;
constexpr std::string_view abc_sha256 = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

void require(bool condition, std::string_view message)
{
    if (!condition) {
        throw std::runtime_error(std::string(message));
    }
}

template <class Operation>
void require_failure(Operation operation, std::string_view message)
{
    try {
        operation();
    } catch (const std::exception&) {
        return;
    }
    throw std::runtime_error(std::string(message));
}

void put(Bytes bytes, std::size_t offset, std::uint64_t value, std::size_t width)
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

void write_file(const fs::path& path, ConstBytes bytes)
{
    std::ofstream file(path, std::ios::binary | std::ios::trunc);
    file.exceptions(std::ios::badbit | std::ios::failbit);
    file.write(reinterpret_cast<const char*>(bytes.data()), static_cast<std::streamsize>(bytes.size()));
    file.close();
}

constexpr std::size_t aligned(std::size_t size)
{
    return (size + 7) & ~std::size_t{7};
}

constexpr std::uint64_t file_ref(std::uint64_t record, std::uint16_t sequence = 7)
{
    return record | (static_cast<std::uint64_t>(sequence) << 48);
}

struct NtfsRecord {
    std::array<std::byte, record_bytes> contents{};
    std::size_t next_attribute = 56;
    std::uint16_t attribute_id = 0;

    NtfsRecord(std::uint32_t number, std::uint16_t flags, std::uint64_t base = 0)
    {
        put_text(contents, 0, "FILE");
        put(contents, 4, 48, 2); // Update sequence array.
        put(contents, 6, 3, 2);
        put(contents, 16, 7, 2); // Record sequence.
        put(contents, 18, flags & 1, 2);
        put(contents, 20, next_attribute, 2);
        put(contents, 22, flags, 2);
        put(contents, 28, record_bytes, 4);
        put(contents, 32, base, 8);
        put(contents, 44, number, 4);
    }

    Bytes attribute(std::uint32_t type, std::size_t length)
    {
        require(next_attribute + length + 8 <= contents.size(), "fixture attribute does not fit");
        auto bytes = Bytes(contents).subspan(next_attribute, length);
        put(bytes, 0, type, 4);
        put(bytes, 4, length, 4);
        put(bytes, 14, attribute_id++, 2);
        next_attribute += length;
        return bytes;
    }

    void content(std::uint32_t type, ConstBytes data)
    {
        constexpr std::size_t value_offset = 24;
        auto bytes = attribute(type, aligned(value_offset + data.size()));
        put(bytes, 16, data.size(), 4);
        put(bytes, 20, value_offset, 2);
        std::ranges::copy(data, bytes.subspan(value_offset).begin());
    }

    void name(std::u16string_view text, std::uint64_t parent, std::uint8_t name_space = 1)
    {
        std::vector<std::byte> value(66 + text.size() * 2);
        put(value, 0, parent, 8);
        put(value, 64, text.size(), 1);
        put(value, 65, name_space, 1);
        for (std::size_t i = 0; i < text.size(); ++i) {
            put(value, 66 + i * 2, text[i], 2);
        }
        content(0x30, value);
    }

    void data(std::string_view text)
    {
        content(0x80, std::as_bytes(std::span(text)));
    }

    struct Run {
        std::uint8_t clusters;
        std::optional<std::int8_t> lcn_delta;
    };

    void data_runs(std::uint64_t size, std::uint64_t initialized, std::span<const Run> runs,
                   std::uint16_t attribute_flags = 0)
    {
        std::vector<std::byte> pairs;
        std::uint64_t total_clusters = 0;
        std::uint64_t physical_clusters = 0;
        for (const auto& run : runs) {
            pairs.push_back(run.lcn_delta ? std::byte{0x11} : std::byte{0x01});
            pairs.push_back(static_cast<std::byte>(run.clusters));
            total_clusters += run.clusters;
            if (run.lcn_delta) {
                pairs.push_back(static_cast<std::byte>(static_cast<std::uint8_t>(*run.lcn_delta)));
                physical_clusters += run.clusters;
            }
        }
        pairs.push_back(std::byte{0});

        const bool sparse = (attribute_flags & 0x8000u) != 0;
        const std::size_t runs_offset = sparse ? 72 : 64;
        auto bytes = attribute(0x80, aligned(runs_offset + pairs.size()));
        put(bytes, 8, 1, 1); // Nonresident.
        put(bytes, 12, attribute_flags, 2);
        put(bytes, 24, total_clusters - 1, 8);
        put(bytes, 32, runs_offset, 2);
        put(bytes, 40, total_clusters * cluster_bytes, 8);
        put(bytes, 48, size, 8);
        put(bytes, 56, initialized, 8);
        if (sparse) {
            put(bytes, 64, physical_clusters * cluster_bytes, 8);
        }
        std::ranges::copy(pairs, bytes.subspan(runs_offset).begin());
    }

    void finish(Bytes record)
    {
        put(contents, next_attribute, 0xffffffff, 4);
        put(contents, 24, next_attribute + 8, 4);
        constexpr std::uint16_t update_sequence = 0xb71a;
        put(contents, 48, update_sequence, 2);
        for (std::size_t i = 1; i <= 2; ++i) {
            auto tail = Bytes(contents).subspan(i * sector_bytes - 2, 2);
            std::ranges::copy(tail, contents.begin() + 48 + i * 2);
            put(tail, 0, update_sequence, 2);
        }
        std::ranges::copy(contents, record.begin());
    }
};

struct NtfsFixture {
    std::vector<std::byte> raw;
    std::size_t start;
    std::size_t records;
    std::size_t clusters;

    explicit NtfsFixture(std::size_t offset = 0, std::size_t record_limit = record_count,
                         std::size_t volume_clusters = cluster_count)
        : raw(offset + volume_clusters * cluster_bytes), start(offset), records(record_limit),
          clusters(volume_clusters)
    {
        require(records >= record_count && records <= 80 && records % 4 == 0, "unsupported fixture MFT size");
        const auto sectors = clusters * cluster_bytes / sector_bytes;
        if (start != 0) {
            put(raw, 450, 0x07, 1);
            put(raw, 454, start / sector_bytes, 4);
            put(raw, 458, sectors, 4);
            put(raw, 510, 0xaa55, 2);
        }

        auto bpb = cluster(0).first(sector_bytes);
        put(bpb, 0, 0x9052eb, 3);
        put_text(bpb, 3, "NTFS    ");
        put(bpb, 11, sector_bytes, 2);
        put(bpb, 13, cluster_bytes / sector_bytes, 1);
        put(bpb, 21, 0xf8, 1);
        put(bpb, 40, sectors - 1, 8);
        put(bpb, 48, 4, 8);
        put(bpb, 56, 64, 8);
        put(bpb, 64, 0xf6, 1); // FILE records are 2^10 bytes.
        put(bpb, 68, 0xf4, 1);
        put(bpb, 510, 0xaa55, 2);
        std::ranges::copy(bpb, raw.end() - sector_bytes);

        // The second MFT run begins at LCN 20. Deleted user records fall in this run.
        for (std::uint32_t id = 0; id < records; ++id) {
            NtfsRecord(id, 1).finish(record(id));
        }
        NtfsRecord mft(0, 1);
        mft.name(u"$MFT", file_ref(5));
        mft.data_runs(records * record_bytes, records * record_bytes,
                      std::array{NtfsRecord::Run{4, 4},
                                 NtfsRecord::Run{static_cast<std::uint8_t>(records / 4 - 4), 16}});
        mft.finish(record(0));

        NtfsRecord root(5, 3);
        root.name(u".", file_ref(5));
        root.finish(record(5));
        set_bitmap();

        NtfsRecord docs(24, 3);
        docs.name(u"docs", file_ref(5));
        docs.finish(record(24));
        NtfsRecord subdir(25, 3);
        subdir.name(u"records", file_ref(24));
        subdir.finish(record(25));

        NtfsRecord resident(26, 0);
        resident.name(u"RESUME~1.TXT", file_ref(25), 2);
        resident.name(u"R\u00e9sum\u00e9.txt", file_ref(25));
        resident.data("abc");
        resident.finish(record(26));

        NtfsRecord fragmented(27, 0);
        fragmented.name(u"fragmented.bin", file_ref(25));
        fragmented.data_runs(8200, 8200, std::array{
            NtfsRecord::Run{1, 80}, NtfsRecord::Run{1, -5}, NtfsRecord::Run{1, 15}});
        fragmented.finish(record(27));
        std::ranges::fill(cluster(80), std::byte{0x41});
        std::ranges::fill(cluster(75), std::byte{0x42});
        std::ranges::fill(cluster(90), std::byte{0x43});

        NtfsRecord reallocated(28, 0);
        reallocated.name(u"reallocated.bin", file_ref(25));
        reallocated.data_runs(4096, 4096, std::array{NtfsRecord::Run{1, 81}});
        reallocated.finish(record(28));
        std::ranges::fill(cluster(81), std::byte{0xee});

        NtfsRecord sparse(29, 0);
        sparse.name(u"sparse.bin", file_ref(25));
        sparse.data_runs(8200, 8200, std::array{
            NtfsRecord::Run{1, 95}, NtfsRecord::Run{1, std::nullopt}, NtfsRecord::Run{1, 1}}, 0x8000);
        sparse.finish(record(29));
        std::ranges::fill(cluster(95), std::byte{0x44});
        std::ranges::fill(cluster(96), std::byte{0x45});

        NtfsRecord encrypted(30, 0);
        encrypted.name(u"encrypted.bin", file_ref(25));
        encrypted.data_runs(4000, 4000, std::array{NtfsRecord::Run{1, 97}}, 0x4000);
        encrypted.finish(record(30));

        NtfsRecord stale(31, 0);
        stale.name(u"detached.txt", file_ref(24, 6));
        stale.data("stale parent sequence");
        stale.finish(record(31));

        NtfsRecord torn(32, 0);
        torn.name(u"torn.txt", file_ref(25));
        torn.data("a damaged update sequence must hide this record");
        torn.finish(record(32));
        record(32)[1022] ^= std::byte{1};

        NtfsRecord partly_initialized(33, 0);
        partly_initialized.name(u"initialized.bin", file_ref(25));
        partly_initialized.data_runs(7000, 4200, std::array{NtfsRecord::Run{2, 85}});
        partly_initialized.finish(record(33));
        std::ranges::fill(cluster(85), std::byte{0x46});
        std::ranges::fill(cluster(86), std::byte{0x47});

        NtfsRecord outside(34, 0);
        outside.name(u"bad-run.bin", file_ref(25));
        outside.data_runs(16, 16, std::array{NtfsRecord::Run{1, -1}});
        outside.finish(record(34));

        NtfsRecord live(35, 1);
        live.name(u"live.txt", file_ref(25));
        live.data("this file is still allocated");
        live.finish(record(35));

        NtfsRecord extension(36, 0, file_ref(27));
        extension.data("extension records are not separate recovered files");
        extension.finish(record(36));
    }

    Bytes record(std::size_t id)
    {
        const auto mft_offset = id < 16 ? 4 * cluster_bytes : 16 * cluster_bytes;
        return Bytes(raw).subspan(start + mft_offset + id * record_bytes, record_bytes);
    }

    Bytes cluster(std::size_t lcn)
    {
        return Bytes(raw).subspan(start + lcn * cluster_bytes, cluster_bytes);
    }

    void set_bitmap(bool nonresident = false)
    {
        std::vector<std::byte> bits((clusters + 7) / 8);
        for (std::uint8_t lcn : {0, 1, 4, 5, 6, 7, 64, 81}) {
            bits[lcn / 8] |= static_cast<std::byte>(1 << (lcn % 8));
        }
        for (std::size_t lcn = 20; lcn < 20 + records / 4 - 4; ++lcn) {
            bits[lcn / 8] |= static_cast<std::byte>(1 << (lcn % 8));
        }
        NtfsRecord bitmap(6, 1);
        bitmap.name(u"$Bitmap", file_ref(5));
        if (nonresident) {
            bits[74 / 8] |= static_cast<std::byte>(1 << (74 % 8));
            std::ranges::copy(bits, cluster(74).begin());
            bitmap.data_runs(bits.size(), bits.size(), std::array{NtfsRecord::Run{1, 74}});
        } else {
            bitmap.content(0x80, bits);
        }
        bitmap.finish(record(6));
    }
};

class FixtureReader final : public recovery::Reader {
public:
    explicit FixtureReader(ConstBytes image) : image_(image) {}

    std::uint64_t size() const noexcept override { return image_.size(); }
    std::uint32_t sector_size() const noexcept override { return sector_bytes; }

    void read(std::uint64_t offset, Bytes destination) override
    {
        if (offset > image_.size() || destination.size() > image_.size() - offset) {
            outside = true;
            throw std::out_of_range("fixture read outside image");
        }
        if (fault && *fault >= offset && *fault - offset < destination.size()) {
            throw std::runtime_error("simulated NTFS source read error");
        }
        std::ranges::copy(image_.subspan(static_cast<std::size_t>(offset), destination.size()),
                          destination.begin());
    }

    bool outside = false;
    std::optional<std::uint64_t> fault;

private:
    ConstBytes image_;
};

std::vector<std::byte> recovered(recovery::NtfsVolume& volume, std::uint64_t id)
{
    std::vector<std::byte> output;
    volume.read_file(id, [&output](ConstBytes bytes) {
        output.insert(output.end(), bytes.begin(), bytes.end());
    });
    return output;
}

void check_output(ConstBytes bytes, std::byte expected, std::string_view message)
{
    require(std::ranges::all_of(bytes, [expected](std::byte value) { return value == expected; }),
            message);
}

void test_scan()
{
    NtfsFixture fixture;
    FixtureReader reader(fixture.raw);
    recovery::NtfsVolume volume(reader, 0, reader.size());
    std::map<std::uint64_t, NtfsDeletedFile> files;
    auto summary = volume.scan_deleted([&files](const NtfsDeletedFile& file) {
        require(files.emplace(file.record_id, file).second, "duplicate MFT record");
        return true;
    });
    require(summary.scanned == record_count - reserved_record_count &&
                summary.deleted == 8 && summary.deleted == files.size() && summary.unreadable == 1,
            "unexpected deleted scan counters");
    require(!files.contains(32) && !files.contains(35) && !files.contains(36),
            "torn, live or extension MFT record leaked into deleted files");
    const auto& resident = files.at(26);
    require(resident.sequence == 7 && resident.name == "R\xc3\xa9sum\xc3\xa9.txt" && resident.size == 3,
            "resident Unicode long name or length was not recovered");
    require(resident.path.find("docs") != std::string::npos &&
                resident.path.find("records") != std::string::npos,
            "parent path was not rebuilt");
    require(files.at(31).path.find("docs") == std::string::npos,
            "sequence-mismatched parent was used to rebuild a deleted path");
    require(files.at(26).status == NtfsRecoveryStatus::ready &&
                files.at(27).status == NtfsRecoveryStatus::ready &&
                files.at(28).status == NtfsRecoveryStatus::reallocated &&
                files.at(29).status == NtfsRecoveryStatus::unsupported &&
                files.at(30).status == NtfsRecoveryStatus::unsupported &&
                files.at(34).status == NtfsRecoveryStatus::corrupt,
            "deleted storage statuses not assigned accurately");
    require(!reader.outside, "scan attempted an out-of-bounds read");

    std::size_t callbacks = 0;
    const auto interrupted = volume.scan_deleted([&callbacks](const NtfsDeletedFile&) {
        ++callbacks;
        return false;
    });
    require(callbacks == 1 && interrupted.scanned < summary.scanned, "scan ignored visitor cancellation");
}

void test_content()
{
    NtfsFixture fixture;
    fixture.set_bitmap(true);
    FixtureReader reader(fixture.raw);
    recovery::NtfsVolume volume(reader, 0, reader.size());
    require(std::ranges::equal(recovered(volume, 26), std::as_bytes(std::span("abc", 3))),
            "resident recovery produced different bytes");

    auto fragmented = recovered(volume, 27);
    require(fragmented.size() == 8200, "fragmented recovery has the wrong length");
    check_output(ConstBytes(fragmented).first(4096), std::byte{0x41}, "first NTFS data run incorrect");
    check_output(ConstBytes(fragmented).subspan(4096, 4096), std::byte{0x42},
                 "negative LCN delta was decoded incorrectly");
    check_output(ConstBytes(fragmented).last(8), std::byte{0x43}, "last partial run incorrect");

    auto initialized = recovered(volume, 33);
    require(initialized.size() == 7000, "initialized-size fixture recovered to the wrong length");
    check_output(ConstBytes(initialized).first(4096), std::byte{0x46}, "first initialized cluster incorrect");
    check_output(ConstBytes(initialized).subspan(4096, 104), std::byte{0x47}, "partial initialized cluster incorrect");
    check_output(ConstBytes(initialized).subspan(4200), std::byte{0}, "uninitialized file tail exposed disk bytes");

    for (auto id : {28u, 29u, 30u, 32u, 34u, 35u, 36u}) {
        bool emitted = false;
        require_failure([&]() { volume.read_file(id, [&emitted](ConstBytes) { emitted = true; }); },
                        "unsafe, corrupt, live or extension record was considered recoverable");
        require(!emitted, "rejected record leaked to output");
    }
    require(!reader.outside, "recovery attempted an out-of-bounds read");
}

void test_damage()
{
    NtfsFixture missing_bitmap;
    missing_bitmap.record(6)[510] ^= std::byte{1};
    FixtureReader no_bitmap(missing_bitmap.raw);
    recovery::NtfsVolume volume(no_bitmap, 0, no_bitmap.size());
    require(volume.deleted_file(26).status == NtfsRecoveryStatus::ready &&
                volume.deleted_file(27).status == NtfsRecoveryStatus::allocation_unknown,
            "damaged $Bitmap did not block nonresident recovery independently of resident data");
    require_failure([&]() { recovered(volume, 27); }, "nonresident file was read without allocation evidence");

    NtfsFixture truncated;
    FixtureReader shorter(ConstBytes(truncated.raw).first(volume_bytes - cluster_bytes));
    require_failure([&]() { recovery::NtfsVolume damaged(shorter, 0, shorter.size()); },
                    "NTFS extent larger than the image was accepted");
    require(!shorter.outside, "opening truncated NTFS attempted an out-of-bounds read");

    NtfsFixture torn_mft;
    torn_mft.record(0)[510] ^= std::byte{1};
    FixtureReader torn(torn_mft.raw);
    require_failure([&]() { recovery::NtfsVolume damaged(torn, 0, torn.size()); },
                    "torn $MFT bootstrap record was accepted");

    NtfsFixture read_error;
    FixtureReader faulty(read_error.raw);
    recovery::NtfsVolume source(faulty, 0, faulty.size());
    faulty.fault = 80 * cluster_bytes;
    require_failure([&]() { recovered(source, 27); }, "NTFS read error was ignored during recovery");
    require(!faulty.outside, "NTFS read fault led to an out-of-bounds read");
}

void test_offset()
{
    NtfsFixture fixture(volume_offset);
    FixtureReader reader(fixture.raw);
    require_failure([&]() { recovery::NtfsVolume wrong(reader, 0, reader.size()); },
                    "partitioned RAW image was accepted as a flat NTFS volume");
    recovery::NtfsVolume volume(reader, volume_offset, volume_bytes);
    require(std::ranges::equal(recovered(volume, 26), std::as_bytes(std::span("abc", 3))),
            "nonzero partition offset returned incorrect resident data");
    auto bytes = recovered(volume, 27);
    check_output(ConstBytes(bytes).first(4096), std::byte{0x41}, "nonzero partition offset read the wrong cluster");
}

std::string file_contents(const fs::path& path)
{
    std::ifstream input(path, std::ios::binary);
    require(input.good(), "recovered output could not be opened");
    return {std::istreambuf_iterator<char>(input), std::istreambuf_iterator<char>()};
}

class SessionPaths {
public:
    void add(const recovery::SessionRecovery& session) { roots_.push_back(session.root()); }

    ~SessionPaths()
    {
        for (const auto& root : roots_) {
            std::error_code ignored;
            fs::remove_all(root, ignored);
        }
    }

private:
    std::vector<fs::path> roots_;
};

void test_session()
{
    NtfsFixture fixture;
    NtfsRecord duplicate(37, 0);
    duplicate.name(u"R\u00e9sum\u00e9.txt", file_ref(25));
    duplicate.data("distinct bytes with the same historical name");
    duplicate.finish(fixture.record(37));
    NtfsRecord unsafe(38, 0);
    unsafe.name(u"..\\escape.txt", file_ref(25));
    unsafe.data("unsafe filename's contents");
    unsafe.finish(fixture.record(38));

    const auto destination = fs::absolute(fs::path(u8"test destination \u0110"));
    fs::create_directories(destination);
    FixtureReader reader(fixture.raw);
    recovery::NtfsVolume volume(reader, 0, reader.size());
    SessionPaths cleanup;
    recovery::SessionRecovery session(destination);
    cleanup.add(session);
    const auto first = session.recover(volume, volume.deleted_file(26));
    require(first.status == recovery::SessionRecoveryStatus::extracted && first.bytes == 3 &&
                first.sha256 == abc_sha256,
            "session did not report the known recovered size and SHA-256");
    require(first.relative_path.generic_u8string() == u8"docs/records/R\u00e9sum\u00e9.txt" &&
                file_contents(session.root() / first.relative_path) == "abc",
            "session did not preserve the validated Unicode name, hierarchy and contents");

    const auto second = session.recover(volume, volume.deleted_file(37));
    require(second.status == recovery::SessionRecoveryStatus::extracted &&
                second.relative_path != first.relative_path &&
                second.relative_path.parent_path() == first.relative_path.parent_path(),
            "same-name deleted records overwrote or discarded one another");
    require(file_contents(session.root() / first.relative_path) == "abc" &&
                file_contents(session.root() / second.relative_path) == "distinct bytes with the same historical name",
            "collision-safe recovery did not preserve both files");

    const auto escaped = session.recover(volume, volume.deleted_file(38));
    require(escaped.status == recovery::SessionRecoveryStatus::extracted &&
                !escaped.relative_path.is_absolute() &&
                escaped.relative_path.generic_string().find("record-38") != std::string::npos &&
                file_contents(session.root() / escaped.relative_path) == "unsafe filename's contents",
            "unsafe historical name did not yield a safe program-generated filename");
    require(!fs::exists(destination / "escape.txt"), "historical name escaped the recovery session");

    recovery::SessionRecovery another(destination);
    cleanup.add(another);
    require(another.root() != session.root(), "a recovery run reused an existing output directory");
}

class SessionInterrupted final : public std::exception {};

bool has_partial_outputs(const fs::path& root)
{
    return std::ranges::any_of(fs::recursive_directory_iterator(root), [](const fs::directory_entry& entry) {
        return entry.path().extension() == ".partial";
    });
}

void test_session_errors()
{
    constexpr std::size_t expected_partial = 1024 * 1024;
    NtfsFixture fixture(0, record_count, 384);
    NtfsRecord large(37, 0);
    large.name(u"large fragmented.bin", file_ref(25));
    large.data_runs(expected_partial + cluster_bytes, expected_partial + cluster_bytes,
                    std::array{NtfsRecord::Run{255, 100}, NtfsRecord::Run{1, -10}, NtfsRecord::Run{1, 1}});
    large.finish(fixture.record(37));
    FixtureReader reader(fixture.raw);
    recovery::NtfsVolume volume(reader, 0, reader.size());
    const auto destination = fs::absolute("session-error-target");
    fs::create_directories(destination);
    SessionPaths cleanup;
    recovery::SessionRecovery session(destination);
    cleanup.add(session);
    const auto resident = session.recover(volume, volume.deleted_file(26));
    require(resident.status == recovery::SessionRecoveryStatus::extracted, "initial resident recovery failed");

    const auto skipped = session.recover(volume, volume.deleted_file(28));
    require(skipped.status == recovery::SessionRecoveryStatus::skipped && skipped.relative_path.empty(),
            "session did not skip a reallocated record");

    const auto fragmented = volume.deleted_file(37);
    reader.fault = 91 * cluster_bytes;
    const auto partial = session.recover(volume, fragmented);
    require(partial.status == recovery::SessionRecoveryStatus::partial &&
                partial.relative_path.empty() && partial.bytes == expected_partial,
            "session did not distinguish an extraction interrupted by a media read error");
    const auto incomplete_path = session.root() / resident.relative_path.parent_path() / "large fragmented.bin";
    require(!fs::exists(incomplete_path) && !has_partial_outputs(session.root()),
            "partial recovery was left looking like a finished file");
    reader.fault.reset();

    bool cancelled = false;
    bool wrote_bytes = false;
    bool staged_as_partial = false;
    try {
        const auto result = session.recover(volume, fragmented, [&] {
            if (wrote_bytes) {
                throw SessionInterrupted{};
            }
        }, [&](std::uint64_t written, std::uint64_t total) {
            wrote_bytes = written > 0 && written < total;
            if (wrote_bytes) {
                staged_as_partial = has_partial_outputs(session.root()) && !fs::exists(incomplete_path);
            }
        });
        (void)result;
    } catch (const SessionInterrupted&) {
        cancelled = true;
    }
    require(cancelled && wrote_bytes, "session did not propagate cancellation during extraction");
    require(staged_as_partial, "unfinished content was visible under the final name during extraction");
    require(!fs::exists(incomplete_path) && !has_partial_outputs(session.root()) &&
                file_contents(session.root() / resident.relative_path) == "abc",
            "cancellation left incomplete data or damaged a previously completed file");

#ifndef _WIN32
    recovery::SessionRecovery alias_case(destination);
    cleanup.add(alias_case);
    recovery::SessionRecovery outside(destination);
    cleanup.add(outside);
    fs::create_directory_symlink(outside.root(), alias_case.root() / "docs");
    const auto alias = alias_case.recover(volume, volume.deleted_file(26));
    require(fs::is_empty(outside.root()), "an output directory alias escaped the session root");
    if (alias.status == recovery::SessionRecoveryStatus::extracted) {
        require(alias.relative_path.parent_path().empty(), "alias recovery did not fall back to the session root");
    }
#endif

    const auto selected_before_reuse = volume.deleted_file(26);
    NtfsRecord reused(26, 1);
    reused.name(u"new-file.txt", file_ref(25));
    reused.data("new live data");
    reused.finish(fixture.record(26));
    const auto stale = session.recover(volume, selected_before_reuse);
    require(stale.status == recovery::SessionRecoveryStatus::failed && stale.relative_path.empty(),
            "recovery accepted a deleted record that was reused after selection");
    require(file_contents(session.root() / resident.relative_path) == "abc",
            "failed metadata revalidation changed the previous extraction");
}

void write_cli_fixtures()
{
    const fs::path directory("ntfs-fixtures");
    fs::create_directories(directory);
    NtfsFixture flat;
    write_file(directory / "volume.raw", flat.raw);
    NtfsFixture with_mbr(volume_offset);
    write_file(directory / "partition.raw", with_mbr.raw);
    write_file(directory / "payload.bin", std::as_bytes(std::span("abc", 3)));
    write_file(directory / "truncated.raw", ConstBytes(flat.raw).first(volume_bytes - cluster_bytes));
}

void write_menu_fixture()
{
    NtfsFixture fixture(0, 80);
    for (std::uint32_t id = 40; id < fixture.records; ++id) {
        const auto suffix = std::to_string(id);
        NtfsRecord file(id, 0);
        file.name(u"entry " + std::u16string(suffix.begin(), suffix.end()) + u".txt", file_ref(25));
        file.data("abc");
        file.finish(fixture.record(id));
    }
    write_file(fs::path(u8"ngu\u1ed3n NTFS.raw"), fixture.raw);
}
} // namespace

int main(int argc, char* argv[])
{
    try {
        require(argc == 2, "expected a test case name");
        const std::string_view name(argv[1]);
        if (name == "fixtures") {
            write_cli_fixtures();
        } else if (name == "menu_fixture") {
            write_menu_fixture();
        } else if (name == "scan") {
            test_scan();
        } else if (name == "content") {
            test_content();
        } else if (name == "damage") {
            test_damage();
        } else if (name == "offset") {
            test_offset();
        } else if (name == "session") {
            test_session();
        } else if (name == "session_errors") {
            test_session_errors();
        } else {
            throw std::invalid_argument("unknown NTFS test case");
        }
        return 0;
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n';
        return 1;
    }
}
