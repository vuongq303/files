#include "recovery/sha256.hpp"

#include <algorithm>
#include <bit>
#include <limits>
#include <stdexcept>

namespace recovery {
namespace {

constexpr std::array<std::uint32_t, 64> round_constants{
    0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
    0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
    0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
    0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
    0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
    0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
    0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
    0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2,
};

} // namespace

void Sha256::compress(std::span<const std::byte, 64> block)
{
    std::array<std::uint32_t, 64> words{};
    for (std::size_t index = 0; index < 16; ++index) {
        for (const auto octet : block.subspan(index * 4, 4)) {
            words[index] = (words[index] << 8) | std::to_integer<std::uint32_t>(octet);
        }
    }
    for (std::size_t index = 16; index < words.size(); ++index) {
        const auto x = words[index - 15];
        const auto y = words[index - 2];
        const auto sigma0 = std::rotr(x, 7) ^ std::rotr(x, 18) ^ (x >> 3);
        const auto sigma1 = std::rotr(y, 17) ^ std::rotr(y, 19) ^ (y >> 10);
        words[index] = words[index - 16] + sigma0 + words[index - 7] + sigma1;
    }

    auto [a, b, c, d, e, f, g, h] = state_;
    for (std::size_t index = 0; index < words.size(); ++index) {
        const auto choose = (e & f) ^ (~e & g);
        const auto majority = (a & b) ^ (a & c) ^ (b & c);
        const auto sigma1 = std::rotr(e, 6) ^ std::rotr(e, 11) ^ std::rotr(e, 25);
        const auto sigma0 = std::rotr(a, 2) ^ std::rotr(a, 13) ^ std::rotr(a, 22);
        const auto temporary = h + sigma1 + choose + round_constants[index] + words[index];
        h = g;
        g = f;
        f = e;
        e = d + temporary;
        d = c;
        c = b;
        b = a;
        a = temporary + sigma0 + majority;
    }
    state_[0] += a;
    state_[1] += b;
    state_[2] += c;
    state_[3] += d;
    state_[4] += e;
    state_[5] += f;
    state_[6] += g;
    state_[7] += h;
}

void Sha256::update(std::span<const std::byte> bytes)
{
    if (bytes.size() > std::numeric_limits<std::uint64_t>::max() / 8 - total_) {
        throw std::length_error("Input exceeds the SHA-256 length limit.");
    }
    total_ += bytes.size();
    while (!bytes.empty()) {
        if (used_ == 0 && bytes.size() >= tail_.size()) {
            compress(bytes.first<64>());
            bytes = bytes.subspan(64);
            continue;
        }
        const auto length = std::min(bytes.size(), tail_.size() - used_);
        std::ranges::copy(bytes.first(length), tail_.begin() + used_);
        bytes = bytes.subspan(length);
        used_ += length;
        if (used_ == tail_.size()) {
            compress(tail_);
            used_ = 0;
        }
    }
}

std::string Sha256::hex_digest() const
{
    auto final = *this;
    final.tail_[final.used_++] = std::byte{0x80};
    if (final.used_ > 56) {
        std::fill(final.tail_.begin() + final.used_, final.tail_.end(), std::byte{});
        final.compress(final.tail_);
        final.used_ = 0;
    }
    std::fill(final.tail_.begin() + final.used_, final.tail_.begin() + 56, std::byte{});
    const auto bit_length = total_ * 8;
    for (unsigned index = 0; index < 8; ++index) {
        final.tail_[63 - index] = static_cast<std::byte>((bit_length >> (index * 8)) & 0xff);
    }
    final.compress(final.tail_);

    constexpr char hex[] = "0123456789abcdef";
    std::string digest;
    digest.reserve(64);
    for (const auto word : final.state_) {
        for (int shift = 28; shift >= 0; shift -= 4) {
            digest += hex[(word >> shift) & 0xf];
        }
    }
    return digest;
}

} // namespace recovery
