#pragma once

#include <cstdint>
#include <filesystem>
#include <functional>
#include <string>

namespace recovery {

class Reader;

struct ImageOptions {
    bool resume = false;
    unsigned retries = 2;
    std::string source_tag;
};

struct ImageResult {
    std::uint64_t bytes = 0;
    std::uint64_t bad_sectors = 0;
    std::string sha256;
};

[[nodiscard]] std::filesystem::path image_state_path(const std::filesystem::path& image);

// The destination pair must be on a different physical source from the reader.
// Keep the source stable throughout acquisition and across resume.
[[nodiscard]] ImageResult create_raw_image(
    Reader& source, const std::filesystem::path& out, const ImageOptions& options,
    const std::function<void()>& check_cancelled = {},
    const std::function<void(std::uint64_t, std::uint64_t)>& progress = {});

} // namespace recovery
