#include "recovery/reader.hpp"

#include <algorithm>
#include <limits>
#include <stdexcept>
#include <string>
#include <string_view>
#include <system_error>

namespace recovery {

ImageReader::ImageReader(const std::filesystem::path& path, std::uint32_t sector_size)
    : sector_size_(sector_size)
{
    if (sector_size != 512 && sector_size != 4096) {
        throw std::invalid_argument("Logical sector size must be 512 or 4096 bytes.");
    }

#ifdef _WIN32
    // Require a filesystem path here. Physical drives have a separate entry point.
    auto native = path.native();
    std::replace(native.begin(), native.end(), L'/', L'\\');
    bool is_extended_file_path = false;
    if (native.starts_with(LR"(\\?\)")) {
        const auto extended = std::wstring_view(native).substr(4);
        const bool drive_letter = !extended.empty() &&
            ((extended[0] >= L'A' && extended[0] <= L'Z') || (extended[0] >= L'a' && extended[0] <= L'z'));
        const bool rooted_drive = extended.size() >= 3 && drive_letter &&
            extended[1] == L':' && extended[2] == L'\\';
        const bool rooted_volume = extended.starts_with(L"Volume{") && extended.size() >= 45 &&
            extended[43] == L'}' && extended[44] == L'\\';
        is_extended_file_path = rooted_drive || rooted_volume || extended.starts_with(LR"(UNC\)");
    }
    if (native.starts_with(LR"(\\.\)") || native.starts_with(LR"(\??\)") ||
        (native.starts_with(LR"(\\?\)") && !is_extended_file_path)) {
        throw std::invalid_argument("Use a regular filesystem path for a RAW image.");
    }
#endif
    std::error_code status_error;
    const auto status = std::filesystem::status(path, status_error);
    if (status_error) {
        throw std::system_error(status_error, "Could not access the RAW image path");
    }
    if (!std::filesystem::exists(status)) {
        throw std::runtime_error("The RAW image path does not exist.");
    }
    if (!std::filesystem::is_regular_file(status)) {
        throw std::invalid_argument("The RAW image path must refer to a regular file.");
    }

    image_.open(path, std::ios::binary | std::ios::in | std::ios::ate);
    if (!image_) {
        throw std::runtime_error("Could not open the RAW image for reading.");
    }

    static_assert(std::numeric_limits<std::streamoff>::digits >= 63);
    const auto end = static_cast<std::streamoff>(image_.tellg());
    if (end < 0) {
        throw std::runtime_error("Could not determine the RAW image size.");
    }
    size_ = static_cast<std::uint64_t>(end);
}

void ImageReader::read(std::uint64_t offset, std::span<std::byte> output)
{
    if (offset > size_ || output.size() > size_ - offset) {
        throw std::out_of_range("RAW image read extends past the end of the source.");
    }
    if (output.empty()) {
        return;
    }

    // Serialize seek + read for callers that share an image reader.
    const std::lock_guard lock(mutex_);
    image_.clear();
    image_.seekg(static_cast<std::streamoff>(offset), std::ios::beg);
    if (!image_) {
        throw std::runtime_error("Could not seek in the RAW image at byte " + std::to_string(offset) + ".");
    }

    constexpr std::size_t max_read = 1024 * 1024;
    static_assert(std::numeric_limits<std::streamsize>::max() >= max_read);
    while (!output.empty()) {
        const auto length = std::min(max_read, output.size());
        const auto requested = static_cast<std::streamsize>(length);
        image_.read(reinterpret_cast<char*>(output.data()), requested);
        if (image_.gcount() != requested || !image_) {
            throw std::runtime_error("Incomplete RAW image read at byte " + std::to_string(offset) +
                                     " (requested " + std::to_string(length) + ", got " +
                                     std::to_string(image_.gcount()) + ").");
        }
        output = output.subspan(length);
        offset += length;
    }
}

} // namespace recovery
