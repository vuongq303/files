#include "cli.hpp"

#include "recovery/destination.hpp"
#include "recovery/imaging.hpp"

#ifdef _WIN32
#include "recovery/disks.hpp"
#endif

#include <chrono>
#include <iomanip>
#include <iostream>
#include <optional>
#include <sstream>

namespace recovery::cli {
namespace {

struct Options {
    std::optional<std::filesystem::path> image;
    std::optional<std::uint32_t> disk;
    std::optional<std::uint32_t> sector;
    std::optional<std::filesystem::path> output;
    std::optional<unsigned> retries;
    bool resume = false;
};

Options parse_image_options(std::span<const std::string> arguments)
{
    Options options;
    for (std::size_t index = 0; index < arguments.size(); ++index) {
        const auto& flag = arguments[index];
        const auto value = [&]() -> const std::string& {
            if (++index >= arguments.size() || arguments[index].empty() || arguments[index].starts_with("--")) {
                throw UsageError("Missing value for " + flag + ".");
            }
            return arguments[index];
        };

        if (flag == "--image" && !options.image) {
            options.image = utf8_path(value());
        } else if (flag == "--disk" && !options.disk) {
            options.disk = parse_number<std::uint32_t>(flag, value());
        } else if (flag == "--sector-size" && !options.sector) {
            options.sector = parse_number<std::uint32_t>(flag, value());
        } else if (flag == "--output" && !options.output) {
            options.output = utf8_path(value());
        } else if (flag == "--retries" && !options.retries) {
            options.retries = parse_number<unsigned>(flag, value());
        } else if (flag == "--resume" && !options.resume) {
            options.resume = true;
        } else {
            throw UsageError("Unknown or repeated option: " + safe_text(flag) + ".");
        }
    }
    if (options.disk.has_value() == options.image.has_value() || !options.output) {
        throw UsageError("image requires --output and exactly one source, --image or --disk.");
    }
    if (options.sector && (!options.image || (options.sector != 512 && options.sector != 4096))) {
        throw UsageError("--sector-size must be 512 or 4096 and requires --image.");
    }
    if (options.retries.value_or(2) > 10) {
        throw UsageError("--retries must be between 0 and 10.");
    }
    const auto basename = options.output->filename().u8string();
    if (!safe_basename(std::string_view(reinterpret_cast<const char*>(basename.data()), basename.size())) ||
        basename.size() > 220) {
        throw UsageError("--output requires a regular filename of at most 220 UTF-8 bytes.");
    }
    return options;
}

class Progress {
public:
    void show(std::uint64_t done, std::uint64_t total)
    {
        const auto now = std::chrono::steady_clock::now();
        const auto elapsed = std::chrono::duration<double>(now - last_time_).count();
        if (elapsed < 1 && done != total) {
            return;
        }
        std::ostringstream line;
        line << "Imaging " << done << '/' << total << " bytes";
        if (elapsed >= 1 && done > last_done_) {
            const auto speed = static_cast<double>(done - last_done_) / elapsed;
            const auto seconds = static_cast<double>(total - done) / speed;
            line << std::fixed << std::setprecision(1) << " (" << speed / (1024 * 1024) << " MiB/s, ETA "
                 << std::setprecision(0) << seconds << " s)";
        }
        std::cerr << line.str() << '\n';
        last_done_ = done;
        last_time_ = now;
    }

private:
    std::chrono::steady_clock::time_point last_time_ = std::chrono::steady_clock::now();
    std::uint64_t last_done_ = 0;
};

} // namespace

void print_image_help()
{
    std::cout << "Usage: recovery image (--image PATH [--sector-size 512|4096] | --disk NUMBER)"
                 " --output PATH [--resume] [--retries 0..10]\n"
                 "Create a RAW image on different storage. Keep the .recovery-state.tsv file for resume"
                 " and the bad-sector map.\n";
}

int run_image_command(std::span<const std::string> arguments)
{
    const auto options = parse_image_options(arguments);
    check_cancelled();
    const auto parent = options.output->has_parent_path() ? options.output->parent_path() : std::filesystem::current_path();

    std::filesystem::path directory;
    std::unique_ptr<Reader> source;
    std::optional<std::filesystem::file_time_type> modified;
    std::string tag;
    if (options.image) {
        directory = ensure_existing_distinct_storage(*options.image, parent);
        modified = std::filesystem::last_write_time(*options.image);
        source = std::make_unique<ImageReader>(*options.image, options.sector.value_or(512));
        const auto path = std::filesystem::absolute(*options.image).lexically_normal().u8string();
        tag = "file:" + std::to_string(modified->time_since_epoch().count()) + ':' + std::string(path.begin(), path.end());
    } else {
#ifdef _WIN32
        directory = ensure_existing_distinct_storage(*options.disk, parent);
        std::cerr << "Warning: image an offline or write-blocked disk. TRIM, BitLocker and failing media can limit recovery.\n";
        source = open_physical_disk(*options.disk);
        tag = "PhysicalDrive" + std::to_string(*options.disk);
#else
        throw std::runtime_error("Physical disk imaging requires Windows. Use --image with a RAW file.");
#endif
    }

    const auto output = directory / options.output->filename();
    Progress progress;
    CancellableReader reader(std::move(source));
    const auto result = create_raw_image(reader, output, {options.resume, options.retries.value_or(2), std::move(tag)},
        check_cancelled, [&](std::uint64_t done, std::uint64_t total) {
            if (modified && std::filesystem::last_write_time(*options.image) != *modified) {
                throw std::runtime_error("The source RAW file changed during imaging.");
            }
            progress.show(done, total);
        });
    const auto state_path = image_state_path(output).u8string();
    std::cout << "Bytes imaged: " << result.bytes
              << "\nBad sectors: " << result.bad_sectors
              << "\nSHA-256: " << result.sha256
              << "\nCheckpoint and bad-sector map: "
              << safe_text(std::string(state_path.begin(), state_path.end())) << '\n';
    if (result.bad_sectors != 0) {
        std::cerr << "Warning: unreadable sector data was zero-filled. The RAW image has missing source data.\n";
        return 3;
    }
    return 0;
}

} // namespace recovery::cli
