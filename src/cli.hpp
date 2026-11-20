#pragma once

#include "recovery/reader.hpp"

#include <charconv>
#include <exception>
#include <memory>
#include <stdexcept>
#include <string>
#include <string_view>
#include <system_error>
#include <utility>

namespace recovery::cli {

class UsageError final : public std::runtime_error {
    using std::runtime_error::runtime_error;
};

class Cancelled final : public std::exception {};

void check_cancelled();
std::string safe_text(std::string_view input);
bool safe_basename(std::string_view name);
int run_menu();

inline std::filesystem::path utf8_path(std::string_view value)
{
    return std::filesystem::path(std::u8string(value.begin(), value.end()));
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

class CancellableReader final : public Reader {
public:
    explicit CancellableReader(std::unique_ptr<Reader> reader) : reader_(std::move(reader)) {}

    std::uint64_t size() const noexcept override { return reader_->size(); }
    std::uint32_t sector_size() const noexcept override { return reader_->sector_size(); }

    void read(std::uint64_t offset, std::span<std::byte> data) override
    {
        check_cancelled();
        reader_->read(offset, data);
    }

private:
    std::unique_ptr<Reader> reader_;
};

void print_image_help();
int run_image_command(std::span<const std::string> arguments);

bool is_ntfs_command(std::string_view command);
void print_ntfs_help(std::string_view command);
int run_ntfs_command(std::string_view command, std::span<const std::string> arguments);

} // namespace recovery::cli
