#pragma once

#include <array>
#include <cstddef>
#include <cstdint>
#include <span>
#include <string>

namespace recovery {

class Sha256 {
public:
    void update(std::span<const std::byte> bytes);
    [[nodiscard]] std::string hex_digest() const;

private:
    void compress(std::span<const std::byte, 64> block);

    std::array<std::uint32_t, 8> state_{
        0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a,
        0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19,
    };
    std::array<std::byte, 64> tail_{};
    std::size_t used_ = 0;
    std::uint64_t total_ = 0;
};

} // namespace recovery
