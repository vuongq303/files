#include "recovery/imaging.hpp"
#include "recovery/reader.hpp"

#include <algorithm>
#include <cstddef>
#include <cstdint>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <map>
#include <random>
#include <span>
#include <stdexcept>
#include <string>
#include <string_view>
#include <utility>
#include <vector>

namespace {
namespace fs = std::filesystem;
using Bytes = std::span<std::byte>;
using ConstBytes = std::span<const std::byte>;
using recovery::ImageOptions;
using recovery::ImageReader;
using recovery::ImageResult;

constexpr std::string_view source_tag = "source fixture identity";

ImageOptions options(bool resume = false, unsigned retries = 2)
{
    return {resume, retries, std::string(source_tag)};
}

void require(bool condition, std::string_view message)
{
    if (!condition) {
        throw std::runtime_error(std::string(message));
    }
}

template<class Failure = std::exception, class Operation>
void require_failure(Operation operation, std::string_view message)
{
    try {
        operation();
    } catch (const Failure&) {
        return;
    }
    throw std::runtime_error(std::string(message));
}

struct FixtureDirectory {
    fs::path path;

    FixtureDirectory()
    {
        std::random_device random;
        for (int attempt = 0; attempt < 10; ++attempt) {
            path = "imaging-fixture-" + std::to_string(random());
            if (fs::create_directory(path)) {
                return;
            }
        }
        throw std::runtime_error("could not create imaging fixture directory");
    }

    ~FixtureDirectory()
    {
        std::error_code ignored;
        fs::remove_all(path, ignored);
    }
};

std::vector<std::byte> patterned_bytes(std::size_t byte_count)
{
    std::vector<std::byte> bytes(byte_count);
    for (std::size_t i = 0; i < bytes.size(); ++i) {
        bytes[i] = static_cast<std::byte>((i * 17 + (i / 512) * 9) % 251);
    }
    return bytes;
}

std::vector<std::byte> read_bytes(const fs::path& path)
{
    std::vector<std::byte> bytes(static_cast<std::size_t>(fs::file_size(path)));
    std::ifstream file(path, std::ios::binary);
    file.exceptions(std::ios::badbit | std::ios::failbit);
    if (!bytes.empty()) {
        file.read(reinterpret_cast<char*>(bytes.data()), static_cast<std::streamsize>(bytes.size()));
    }
    return bytes;
}

void write_bytes(const fs::path& path, ConstBytes bytes, std::ios::openmode mode = std::ios::trunc)
{
    std::ofstream file(path, std::ios::binary | mode);
    file.exceptions(std::ios::badbit | std::ios::failbit);
    if (!bytes.empty()) {
        file.write(reinterpret_cast<const char*>(bytes.data()), static_cast<std::streamsize>(bytes.size()));
    }
    file.close();
}

void write_text(const fs::path& path, std::string_view text, std::ios::openmode mode = std::ios::trunc)
{
    write_bytes(path, std::as_bytes(std::span(text)), mode);
}

std::string read_text(const fs::path& path)
{
    const auto bytes = read_bytes(path);
    if (bytes.empty()) {
        return {};
    }
    return {reinterpret_cast<const char*>(bytes.data()), bytes.size()};
}

class FaultReader final : public recovery::Reader {
public:
    FaultReader(ConstBytes source, std::uint32_t logical_sector_size)
        : bytes_(source), sector_size_(logical_sector_size) {}

    std::uint64_t size() const noexcept override { return bytes_.size(); }
    std::uint32_t sector_size() const noexcept override { return sector_size_; }

    void read(std::uint64_t offset, Bytes output) override
    {
        if (offset > bytes_.size() || output.size() > bytes_.size() - offset ||
            offset % sector_size_ != 0 || output.size() % sector_size_ != 0) {
            throw std::out_of_range("imager requested a sector outside the simulated disk");
        }
        const auto first_sector = offset / sector_size_;
        const auto sector_count = output.size() / sector_size_;
        bool fault = false;
        for (auto& [lba, state] : faults) {
            if (lba < first_sector || lba - first_sector >= sector_count) {
                continue;
            }
            if (sector_count == 1) {
                ++state.single_attempts;
            }
            if (sector_count > 1 || state.single_attempts <= state.fail_attempts) {
                fault = true;
            }
        }
        const auto source = bytes_.subspan(static_cast<std::size_t>(offset), output.size());
        if (fault) {
            // A failed reader may have filled its destination partially before reporting an error.
            std::ranges::copy(source.first(source.size() / 2), output.begin());
            throw std::runtime_error("simulated media read error");
        }
        std::ranges::copy(source, output.begin());
    }

    struct Fault {
        unsigned fail_attempts;
        unsigned single_attempts = 0;
    };
    std::map<std::uint64_t, Fault> faults;

private:
    ConstBytes bytes_;
    std::uint32_t sector_size_;
};

void test_copy()
{
    const FixtureDirectory fixture;
    constexpr std::string_view expected[] = {
        "edb63e787bf970cea52cc7813d88a8175948c89f146c567ee360b5d1ecf9c00f",
        "66ec3e03024828e7efac1e1e1331f4b384225b8259952dd921398f5944e4f6ff",
    };
    for (std::uint32_t sector_size : {512u, 4096u}) {
        const auto source = fixture.path / ("source-" + std::to_string(sector_size) + ".raw");
        const auto output = fixture.path / ("output-" + std::to_string(sector_size) + ".raw");
        const auto data = patterned_bytes(static_cast<std::size_t>(sector_size) * 7);
        write_bytes(source, data);
        ImageReader reader(source, sector_size);
        std::vector<std::uint64_t> checkpoints;
        const auto result = recovery::create_raw_image(reader, output, options(), {},
            [&](std::uint64_t bytes, std::uint64_t total) {
                require(total == data.size() && bytes <= total, "imaging progress reported incorrect size");
                checkpoints.push_back(bytes);
            });

        require(result.bytes == data.size() && result.bad_sectors == 0 &&
                    result.sha256 == expected[sector_size == 512 ? 0 : 1],
                "RAW image totals or independent SHA-256 mismatch");
        require(read_bytes(source) == data && read_bytes(output) == data,
                "RAW image differs from the source or imaging changed the source");
        require(checkpoints.size() >= 2 && checkpoints.front() == 0 && checkpoints.back() == data.size() &&
                    std::ranges::is_sorted(checkpoints),
                "imaging progress did not span the complete copy");
    }

    const auto source = fixture.path / "partial-source.raw";
    const auto output = fixture.path / "partial-output.raw";
    const auto data = patterned_bytes(701);
    write_bytes(source, data);
    ImageReader reader(source);
    const auto result = recovery::create_raw_image(reader, output, options());
    require(result.bytes == data.size() && result.bad_sectors == 0 && read_bytes(output) == data,
            "imaging altered the final partial sector of a RAW source");
}

void test_retries()
{
    const FixtureDirectory fixture;
    constexpr std::uint32_t sector_size = 4096;
    const auto data = patterned_bytes(sector_size * 32);
    FaultReader source(data, sector_size);
    source.faults.emplace(4, FaultReader::Fault{20});
    source.faults.emplace(5, FaultReader::Fault{1});
    const auto output = fixture.path / "bad.raw";
    const auto result = recovery::create_raw_image(source, output, options(false, 2));

    require(result.bad_sectors == 1 && result.bytes == data.size(),
            "imaging returned the wrong damaged sector or byte count");
    require(source.faults.at(4).single_attempts == 3 && source.faults.at(5).single_attempts == 2,
            "imaging did not honor the configured sector retry budget");
    auto expected = data;
    std::ranges::fill(Bytes(expected).subspan(4 * sector_size, sector_size), std::byte{0});
    require(read_bytes(output) == expected, "imager replaced valid bytes or left partial bad-sector data");
    require(result.sha256 == "b7644a0a90586cf5aac26cf540c7517e2cba2009e316911d58d46a8c516cda20",
            "checksum of zero-filled RAW image differs from independent SHA-256");
    const auto state = read_text(recovery::image_state_path(output));
    const auto data_row = "\nD\t0\t" + std::to_string(data.size()) + "\t" + result.sha256 + "\t4:1\t";
    const auto complete_row = "\nC\t" + std::to_string(data.size()) + "\t1\t" + result.sha256 + "\t";
    require(state.find(data_row) != std::string::npos && state.find(complete_row) != std::string::npos,
            "TSV sidecar did not record the exact zero-filled LBA and completed image digest");

    const auto resumed = recovery::create_raw_image(source, output, options(true));
    require(resumed.bad_sectors == 1 && resumed.sha256 == result.sha256 && read_bytes(output) == expected,
            "completed resume lost its bad-sector state or changed the verified RAW");

    FaultReader no_retries(data, sector_size);
    no_retries.faults.emplace(4, FaultReader::Fault{1});
    const auto zero_retry = recovery::create_raw_image(no_retries, fixture.path / "zero-retry.raw", options(false, 0));
    require(zero_retry.bad_sectors == 1 && no_retries.faults.at(4).single_attempts == 1,
            "zero retries permitted more than one isolated-sector read");
}

class Interrupted final : public std::exception {};

std::uint64_t interrupt_after_checkpoint(ImageReader& source, const fs::path& output)
{
    std::uint64_t committed = 0;
    require_failure<Interrupted>([&] {
        (void)recovery::create_raw_image(source, output, options(), [&] {
            if (committed > 0) {
                throw Interrupted{};
            }
        }, [&](std::uint64_t bytes, std::uint64_t) { committed = bytes; });
    }, "imaging ignored cancellation after a durable checkpoint");
    require(committed > 0 && committed < source.size() && fs::file_size(output) == committed,
            "cancelled imaging did not retain a partial RAW at the committed boundary");
    require(fs::is_regular_file(recovery::image_state_path(output)), "cancelled imaging lost its sidecar");
    return committed;
}

void test_resume()
{
    const FixtureDirectory fixture;
    const auto source = fixture.path / "source.raw";
    const auto output = fixture.path / "resumed.raw";
    const auto reference = fixture.path / "reference.raw";
    const auto data = patterned_bytes(12 * 1024 * 1024 + 4096);
    write_bytes(source, data);
    ImageReader reader(source, 4096);
    const auto committed = interrupt_after_checkpoint(reader, output);

    // Simulate a RAW write and journal line interrupted before checkpoint commit.
    write_text(output, "uncommitted bytes after the RAW boundary", std::ios::app);
    write_text(recovery::image_state_path(output), "incomplete checkpoint", std::ios::app);
    std::vector<std::uint64_t> checkpoints;
    const auto result = recovery::create_raw_image(reader, output, options(true), {},
        [&](std::uint64_t bytes, std::uint64_t) { checkpoints.push_back(bytes); });
    const auto fresh = recovery::create_raw_image(reader, reference, options());
    require(!checkpoints.empty() && checkpoints.front() == committed && checkpoints.back() == data.size(),
            "resume did not begin at the validated checkpoint");
    require(result.bytes == fresh.bytes && result.bad_sectors == 0 && result.sha256 == fresh.sha256 &&
                read_bytes(output) == data && read_bytes(source) == data,
            "resumed RAW did not match a fresh imaging run or imaging changed the source");
}

void test_tamper()
{
    const FixtureDirectory fixture;
    const auto source = fixture.path / "source.raw";
    const auto modified = fixture.path / "modified.raw";
    const auto output = fixture.path / "output.raw";
    auto data = patterned_bytes(9 * 1024 * 1024);
    write_bytes(source, data);
    ImageReader reader(source);
    interrupt_after_checkpoint(reader, output);
    const auto state_path = recovery::image_state_path(output);
    const auto raw = read_bytes(output);
    const auto state = read_text(state_path);
    require(!state.empty(), "checkpoint has no state data");

    auto corrupted_raw = raw;
    corrupted_raw[1024] ^= std::byte{1};
    write_bytes(output, corrupted_raw);
    require_failure([&] { (void)recovery::create_raw_image(reader, output, options(true)); },
                    "resume accepted a damaged committed RAW prefix");
    require(read_bytes(output) == corrupted_raw && read_text(state_path) == state,
            "rejected RAW tampering changed the image or checkpoint");
    write_bytes(output, raw);

    auto corrupted_state = state;
    corrupted_state.front() = state.front() == '!' ? '?' : '!';
    write_text(state_path, corrupted_state);
    require_failure([&] { (void)recovery::create_raw_image(reader, output, options(true)); },
                    "resume accepted a corrupt checkpoint header");
    require(read_bytes(output) == raw && read_text(state_path) == corrupted_state,
            "rejected checkpoint tampering changed the image or checkpoint");

    corrupted_state = state;
    const auto last_digest = corrupted_state.rfind('\t');
    require(last_digest != std::string::npos && last_digest + 1 < corrupted_state.size(),
            "data checkpoint row omitted its digest");
    auto& digit = corrupted_state[last_digest + 1];
    digit = digit == '0' ? '1' : '0';
    write_text(state_path, corrupted_state);
    require_failure([&] { (void)recovery::create_raw_image(reader, output, options(true)); },
                    "resume accepted a malformed committed checkpoint digest");
    require(read_bytes(output) == raw && read_text(state_path) == corrupted_state,
            "failed checkpoint digest verification rewrote an existing artifact");
    write_text(state_path, state);

    data.front() ^= std::byte{1};
    write_bytes(modified, data);
    ImageReader modified_reader(modified);
    require_failure([&] { (void)recovery::create_raw_image(modified_reader, output, options(true)); },
                    "resume accepted a modified source fingerprint");
    auto different_tag = options(true);
    different_tag.source_tag = "another source";
    require_failure([&] { (void)recovery::create_raw_image(reader, output, different_tag); },
                    "resume accepted a different source identity");
    require(read_bytes(output) == raw && read_text(state_path) == state,
            "rejected source identity changed the image or checkpoint");
}

void test_exclusive()
{
    const FixtureDirectory fixture;
    const auto source = fixture.path / "source.raw";
    const auto output = fixture.path / "output.raw";
    const auto state_path = recovery::image_state_path(output);
    const auto data = patterned_bytes(8192);
    write_bytes(source, data);
    ImageReader reader(source);

    write_text(output, "existing raw file");
    require_failure([&] { (void)recovery::create_raw_image(reader, output, options()); },
                    "imaging overwrote an existing RAW file");
    require(read_text(output) == "existing raw file" && !fs::exists(state_path),
            "output collision changed the existing RAW or created a sidecar");
    require_failure([&] { (void)recovery::create_raw_image(reader, output, options(true)); },
                    "resume accepted an output without a checkpoint");
    fs::remove(output);

    write_text(state_path, "existing checkpoint");
    require_failure([&] { (void)recovery::create_raw_image(reader, output, options()); },
                    "imaging overwrote an existing checkpoint");
    require(read_text(state_path) == "existing checkpoint" && !fs::exists(output),
            "sidecar collision changed the existing checkpoint or created a RAW image");
    fs::remove(state_path);

    require_failure([&] { (void)recovery::create_raw_image(reader, output, options(false, 11)); },
                    "imaging accepted more than ten retries");
    require(!fs::exists(output) && !fs::exists(state_path) && read_bytes(source) == data,
            "invalid imaging options created artifacts or changed the source");

    const auto empty = fixture.path / "empty.raw";
    write_bytes(empty, {});
    ImageReader empty_reader(empty);
    require_failure([&] { (void)recovery::create_raw_image(empty_reader, output, options()); },
                    "imaging accepted an empty source");
    require(!fs::exists(output) && !fs::exists(state_path),
            "imaging an empty source created artifacts");
}
} // namespace

int main(int argc, char* argv[])
{
    try {
        require(argc == 2, "expected an imaging test case name");
        const std::string_view test(argv[1]);
        if (test == "copy") {
            test_copy();
        } else if (test == "retries") {
            test_retries();
        } else if (test == "resume") {
            test_resume();
        } else if (test == "tamper") {
            test_tamper();
        } else if (test == "exclusive") {
            test_exclusive();
        } else {
            throw std::invalid_argument("unknown imaging test case");
        }
        return 0;
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n';
        return 1;
    }
}
