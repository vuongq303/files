#pragma once

#include <cstddef>
#include <cstdint>
#include <filesystem>
#include <memory>
#include <span>

namespace recovery {

// Owns an exclusively opened image or checkpoint file. Files persist on close.
// I/O on one instance must be serialized by the caller.
class ImageFile final {
public:
    ImageFile(const std::filesystem::path& path, bool resume);
    ~ImageFile();

    ImageFile(const ImageFile&) = delete;
    ImageFile& operator=(const ImageFile&) = delete;

    [[nodiscard]] std::uint64_t size() const;
    void read(std::uint64_t offset, std::span<std::byte> data);
    void write(std::uint64_t offset, std::span<const std::byte> data);
    void truncate(std::uint64_t length);
    void flush();

    // Removes only the new file created by this object, if its identity is intact.
    void discard_new() noexcept;

private:
    struct State;
    std::unique_ptr<State> state_;
};

} // namespace recovery
