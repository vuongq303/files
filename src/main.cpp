#include "recovery/partitions.hpp"
#include "recovery/reader.hpp"

#ifdef _WIN32
#include "recovery/disks.hpp"
#include <windows.h>
#endif

#include <algorithm>
#include <atomic>
#include <charconv>
#include <csignal>
#include <filesystem>
#include <iostream>
#include <memory>
#include <optional>
#include <stdexcept>
#include <string>
#include <string_view>
#include <system_error>
#include <utility>
#include <vector>

namespace {

constexpr int failure = 1;
constexpr int invalid_usage = 2;
constexpr int interrupted = 130;

std::atomic<bool> stop_requested{false};
static_assert(decltype(stop_requested)::is_always_lock_free);

class Cancelled final : public std::exception {};
class UsageError final : public std::runtime_error {
    using std::runtime_error::runtime_error;
};

#ifdef _WIN32
BOOL WINAPI request_stop(DWORD event)
{
    if (event == CTRL_C_EVENT || event == CTRL_BREAK_EVENT) {
        stop_requested.store(true, std::memory_order_relaxed);
        return TRUE;
    }
    return FALSE;
}
#else
void request_stop(int)
{
    stop_requested.store(true, std::memory_order_relaxed);
}
#endif

void check_cancelled()
{
    if (stop_requested.load(std::memory_order_relaxed)) {
        throw Cancelled{};
    }
}

class CancellableReader final : public recovery::Reader {
public:
    explicit CancellableReader(std::unique_ptr<recovery::Reader> reader)
        : reader_(std::move(reader)) {}

    std::uint64_t size() const noexcept override { return reader_->size(); }
    std::uint32_t sector_size() const noexcept override { return reader_->sector_size(); }

    void read(std::uint64_t offset, std::span<std::byte> data) override
    {
        check_cancelled();
        reader_->read(offset, data);
    }

private:
    std::unique_ptr<recovery::Reader> reader_;
};

struct Options {
    std::optional<std::filesystem::path> image;
    std::optional<std::uint32_t> disk;
    std::optional<std::uint32_t> sector_size;
    std::optional<std::uint64_t> lba;
    std::optional<std::uint64_t> count;
};

std::string safe_text(std::string_view input)
{
    std::string result;
    result.reserve(input.size());
    for (const auto ch : input) {
        const auto byte = static_cast<unsigned char>(ch);
        result += (byte < 32 || byte == 127) ? '?' : ch;
    }
    return result;
}

void print_help(std::string_view command = {})
{
    if (command == "disks") {
        std::cout << "Usage: recovery disks\n"
                     "List physical disks and their geometry on Windows.\n";
    } else if (command == "partitions") {
        std::cout << "Usage: recovery partitions (--image PATH [--sector-size 512|4096] | --disk NUMBER)\n"
                     "Read MBR/GPT and list the partitions. Prefer a RAW image.\n";
    } else if (command == "read") {
        std::cout << "Usage: recovery read (--image PATH [--sector-size 512|4096] | --disk NUMBER)"
                     " --lba LBA [--count SECTORS]\n"
                     "Print the requested sectors in hex. The default count is 1.\n";
    } else {
        std::cout << "Advanced Recovery CLI 0.1.0\n"
                     "Usage: recovery <disks|partitions|read> [options]\n"
                     "Run recovery <command> --help for details.\n";
    }
}

template<class Number>
Number parse_number(std::string_view flag, std::string_view argument)
{
    Number number{};
    const auto end = argument.data() + argument.size();
    const auto result = std::from_chars(argument.data(), end, number);
    if (result.ec != std::errc{} || result.ptr != end) {
        throw UsageError(std::string(flag) + " expects an unsigned decimal integer in range.");
    }
    return number;
}

Options parse_options(std::span<const std::string> arguments, bool reading)
{
    Options options;
    for (std::size_t index = 0; index < arguments.size(); ++index) {
        const auto& flag = arguments[index];
        const auto get_value = [&]() -> const std::string& {
            if (++index == arguments.size() || arguments[index].empty() ||
                arguments[index].starts_with("--")) {
                throw UsageError("Missing value for " + flag + ".");
            }
            return arguments[index];
        };

        if (flag == "--image" && !options.image) {
            const auto& path = get_value();
            options.image = std::filesystem::path(std::u8string(path.begin(), path.end()));
        } else if (flag == "--disk" && !options.disk) {
            options.disk = parse_number<std::uint32_t>(flag, get_value());
        } else if (flag == "--sector-size" && !options.sector_size) {
            options.sector_size = parse_number<std::uint32_t>(flag, get_value());
        } else if (reading && flag == "--lba" && !options.lba) {
            options.lba = parse_number<std::uint64_t>(flag, get_value());
        } else if (reading && flag == "--count" && !options.count) {
            options.count = parse_number<std::uint64_t>(flag, get_value());
        } else {
            throw UsageError("Unknown or repeated option: " + safe_text(flag) + ".");
        }
    }

    if (options.image.has_value() == options.disk.has_value()) {
        throw UsageError("Specify exactly one source: --image PATH or --disk NUMBER.");
    }
    if (options.sector_size) {
        if (!options.image) {
            throw UsageError("--sector-size is only valid with --image.");
        }
        if (*options.sector_size != 512 && *options.sector_size != 4096) {
            throw UsageError("--sector-size must be 512 or 4096.");
        }
    }
    if (reading && !options.lba) {
        throw UsageError("read requires --lba.");
    }
    if (options.count == 0) {
        throw UsageError("--count must be greater than zero.");
    }
    return options;
}

std::unique_ptr<recovery::Reader> open_source(const Options& options)
{
    if (options.image) {
        return std::make_unique<recovery::ImageReader>(*options.image, options.sector_size.value_or(512));
    }
#ifdef _WIN32
    std::cerr << "Warning: reading live media. Prefer a RAW image. SSD TRIM, BitLocker and bad sectors"
                 " can limit recovery.\n";
    return recovery::open_physical_disk(*options.disk);
#else
    throw std::runtime_error("Physical disks require Windows. Use --image to read a RAW image.");
#endif
}

int show_disks()
{
#ifdef _WIN32
    const auto result = recovery::list_physical_disks();
    for (const auto& diagnostic : result.diagnostics) {
        std::cerr << "Warning: " << safe_text(diagnostic) << '\n';
    }
    if (result.disks.empty()) {
        throw std::runtime_error("No physical disks were identified.");
    }

    std::cout << "Number\tSize (bytes)\tLogical sector (bytes)\n";
    for (const auto& disk : result.disks) {
        std::cout << disk.number << '\t'
                  << (disk.size ? std::to_string(*disk.size) : "unknown") << '\t'
                  << (disk.sector_size ? std::to_string(*disk.sector_size) : "unknown") << '\n';
    }
    return 0;
#else
    throw std::runtime_error("Physical disk enumeration requires Windows.");
#endif
}

int show_partitions(recovery::Reader& reader)
{
    const auto report = recovery::read_partitions(reader);
    check_cancelled();
    const char* scheme = "none";
    if (report.scheme == recovery::PartitionScheme::mbr) {
        scheme = "MBR";
    } else if (report.scheme == recovery::PartitionScheme::gpt) {
        scheme = "GPT";
    }

    std::cout << "Scheme: " << scheme << '\n'
              << "Logical sector: " << reader.sector_size() << " bytes\n"
              << "Number\tFirst LBA\tLast LBA\tType\tName\n";
    for (const auto& partition : report.partitions) {
        std::cout << partition.number << '\t' << partition.first_lba << '\t' << partition.last_lba
                  << '\t' << safe_text(partition.type) << '\t' << safe_text(partition.name) << '\n';
    }
    for (const auto& warning : report.warnings) {
        std::cerr << "Warning: " << safe_text(warning) << '\n';
    }
    if (report.scheme == recovery::PartitionScheme::none) {
        std::cerr << "Error: no valid MBR or GPT table was identified.\n";
        return failure;
    }
    return 0;
}

void append_hex(std::string& text, std::uint64_t value, int digits)
{
    constexpr std::string_view hex = "0123456789ABCDEF";
    for (int shift = (digits - 1) * 4; shift >= 0; shift -= 4) {
        text += hex[(value >> shift) & 0xf];
    }
}

int show_sectors(recovery::Reader& reader, std::uint64_t lba, std::uint64_t count)
{
    const auto sector_size = reader.sector_size();
    const auto sector_count = reader.size() / sector_size;
    if (lba >= sector_count || count > sector_count - lba) {
        throw std::out_of_range("Requested sectors extend beyond the complete sectors in the source.");
    }

    // Both supported sector sizes are multiples of a 16-byte display row.
    constexpr std::size_t chunk_size = 64 * 1024;
    std::vector<std::byte> buffer(chunk_size);
    std::string output;
    output.reserve(chunk_size * 5);
    auto offset = lba * sector_size;
    auto remaining = count * sector_size;
    while (remaining > 0) {
        const auto length = static_cast<std::size_t>(std::min<std::uint64_t>(remaining, buffer.size()));
        reader.read(offset, std::span(buffer).first(length));
        check_cancelled();
        output.clear();
        for (std::size_t row = 0; row < length; row += 16) {
            append_hex(output, offset + row, 16);
            output += ':';
            for (const auto byte : std::span(buffer).subspan(row, 16)) {
                output += ' ';
                append_hex(output, std::to_integer<unsigned char>(byte), 2);
            }
            output += '\n';
        }
        std::cout.write(output.data(), static_cast<std::streamsize>(output.size()));
        if (!std::cout) {
            throw std::runtime_error("Could not write the sector dump to standard output.");
        }
        remaining -= length;
        offset += length;
    }

    return 0;
}

int run(std::span<const std::string> arguments)
{
    if (arguments.empty() || (arguments.size() == 1 && arguments.front() == "--help")) {
        print_help();
        return 0;
    }

    const auto& command = arguments.front();
    const auto options = arguments.subspan(1);
    if (command != "disks" && command != "partitions" && command != "read") {
        throw UsageError("Unknown command: " + safe_text(command) + ".");
    }
    if (options.size() == 1 && options.front() == "--help") {
        print_help(command);
        return 0;
    }
    if (command == "disks") {
        if (!options.empty()) {
            throw UsageError("disks accepts only --help.");
        }
        return show_disks();
    }

    const bool reading = command == "read";
    const auto parsed = parse_options(options, reading);
    check_cancelled();
    CancellableReader reader(open_source(parsed));
    if (reading) {
        return show_sectors(reader, *parsed.lba, parsed.count.value_or(1));
    }
    return show_partitions(reader);
}

#ifdef _WIN32
std::string utf8(const wchar_t* value)
{
    const int length = WideCharToMultiByte(CP_UTF8, WC_ERR_INVALID_CHARS, value, -1, nullptr, 0, nullptr, nullptr);
    if (length == 0) {
        throw UsageError("Could not decode a command-line argument as UTF-16.");
    }
    std::string result(static_cast<std::size_t>(length), '\0');
    if (WideCharToMultiByte(CP_UTF8, WC_ERR_INVALID_CHARS, value, -1,
                            result.data(), length, nullptr, nullptr) == 0) {
        throw UsageError("Could not decode a command-line argument as UTF-16.");
    }
    result.pop_back();
    return result;
}

class ConsoleCodePage {
public:
    ConsoleCodePage()
    {
        DWORD mode = 0;
        if (GetConsoleMode(GetStdHandle(STD_OUTPUT_HANDLE), &mode) ||
            GetConsoleMode(GetStdHandle(STD_ERROR_HANDLE), &mode)) {
            const UINT current = GetConsoleOutputCP();
            if (current != 0 && current != CP_UTF8 && SetConsoleOutputCP(CP_UTF8)) {
                previous_ = current;
            }
        }
    }

    ~ConsoleCodePage()
    {
        if (previous_ != 0) {
            SetConsoleOutputCP(previous_);
        }
    }

private:
    UINT previous_ = 0;
};
#endif

} // namespace

#ifdef _WIN32
int wmain(int argc, wchar_t* argv[])
#else
int main(int argc, char* argv[])
#endif
{
#ifdef _WIN32
    SetErrorMode(GetErrorMode() | SEM_FAILCRITICALERRORS | SEM_NOOPENFILEERRORBOX);
    const ConsoleCodePage code_page;
#endif
    try {
#ifdef _WIN32
        if (!SetConsoleCtrlHandler(request_stop, TRUE)) {
            throw std::runtime_error("Could not register Ctrl+C handling.");
        }
#else
        if (std::signal(SIGINT, request_stop) == SIG_ERR) {
            throw std::runtime_error("Could not register Ctrl+C handling.");
        }
#endif
        std::vector<std::string> arguments;
        for (int index = 1; index < argc; ++index) {
#ifdef _WIN32
            arguments.push_back(utf8(argv[index]));
#else
            arguments.emplace_back(argv[index]);
#endif
        }
        const auto result = run(arguments);
        check_cancelled();
        if (!std::cout.flush()) {
            throw std::runtime_error("Could not flush standard output.");
        }
        return result;
    } catch (const Cancelled&) {
        std::cout.flush();
        std::cerr << "Cancelled by user.\n";
        return interrupted;
    } catch (const UsageError& error) {
        std::cerr << "Error: " << safe_text(error.what()) << " Run recovery --help.\n";
        return invalid_usage;
    } catch (const std::exception& error) {
        std::cerr << "Error: " << safe_text(error.what()) << '\n';
        return failure;
    }
}
