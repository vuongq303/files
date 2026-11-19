#pragma once

#include <cstddef>
#include <cstdint>
#include <filesystem>
#include <fstream>
#include <mutex>
#include <span>

namespace recovery {

class Reader {
public:
    virtual ~Reader() = default;

    [[nodiscard]] virtual std::uint64_t size() const noexcept = 0;
    [[nodiscard]] virtual std::uint32_t sector_size() const noexcept = 0;

    // Returns only after filling the entire buffer. Discard its contents on error.
    virtual void read(std::uint64_t offset, std::span<std::byte> output) = 0;
};

class ImageReader final : public Reader {
public:
    explicit ImageReader(const std::filesystem::path& path, std::uint32_t sector_size = 512);

    [[nodiscard]] std::uint64_t size() const noexcept override { return size_; }
    [[nodiscard]] std::uint32_t sector_size() const noexcept override { return sector_size_; }
    void read(std::uint64_t offset, std::span<std::byte> output) override;

private:
    std::ifstream image_;
    std::mutex mutex_;
    std::uint64_t size_ = 0;
    std::uint32_t sector_size_;
};

} // namespace recovery
