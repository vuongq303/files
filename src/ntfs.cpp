#include "recovery/ntfs.hpp"

#include "recovery/reader.hpp"

#include <algorithm>
#include <array>
#include <bit>
#include <limits>
#include <optional>
#include <stdexcept>
#include <string_view>
#include <unordered_map>
#include <utility>
#include <vector>

namespace recovery {
namespace {

using Bytes = std::span<const std::byte>;
using MutableBytes = std::span<std::byte>;
constexpr std::uint64_t first_user_record = 24;
constexpr std::uint64_t record_id_mask = (std::uint64_t{1} << 48) - 1;
constexpr std::size_t io_size = 1024 * 1024;
constexpr std::size_t bitmap_page_size = 64 * 1024;
constexpr std::size_t fixup_stride = 512;

class Corrupt final : public std::runtime_error {
    using std::runtime_error::runtime_error;
};

class Unsupported final : public std::runtime_error {
    using std::runtime_error::runtime_error;
};

unsigned octet(Bytes bytes, std::size_t offset) {
    return std::to_integer<unsigned>(bytes[offset]);
}

std::uint64_t number(Bytes bytes, std::size_t offset, std::size_t width) {
    std::uint64_t value = 0;
    for (std::size_t index = 0; index < width; ++index) {
        value |= std::uint64_t{octet(bytes, offset + index)} << (index * 8);
    }
    return value;
}

bool has_text(Bytes bytes, std::size_t offset, std::string_view text) {
    return std::ranges::equal(bytes.subspan(offset, text.size()), text,
                              [](std::byte left, char right) {
                                  return std::to_integer<unsigned char>(left) == static_cast<unsigned char>(right);
                              });
}

bool zeroed(Bytes bytes) {
    return std::ranges::all_of(bytes, [](std::byte value) { return value == std::byte{}; });
}

std::uint64_t power_of_two_size(unsigned field) {
    const unsigned exponent = 256 - field;
    if (exponent > 31) {
        throw Corrupt("Invalid NTFS size exponent");
    }
    return std::uint64_t{1} << exponent;
}

struct Geometry {
    std::uint64_t cluster_count;
    std::uint64_t cluster_size;
    std::uint64_t mft_lcn;
    std::uint64_t mirror_lcn;
    std::size_t record_size;
};

Geometry boot_geometry(Reader& source, std::uint64_t start, std::uint64_t length) {
    const auto sector_size = source.sector_size();
    if (sector_size != 512 && sector_size != 4096) {
        throw Unsupported("NTFS requires a logical sector size of 512 or 4096 bytes");
    }
    if (start % sector_size != 0 || start > source.size() ||
        length > source.size() - start || length < sector_size) {
        throw Corrupt("NTFS volume range is outside the source or is unaligned");
    }
    std::vector<std::byte> boot(sector_size);
    source.read(start, boot);
    const auto jump = octet(boot, 0);
    if ((jump != 0xE9 && (jump != 0xEB || octet(boot, 2) != 0x90)) ||
        !has_text(boot, 3, "NTFS    ") || number(boot, 510, 2) != 0xAA55) {
        throw Corrupt("No valid NTFS boot signature at the volume offset");
    }
    if (number(boot, 11, 2) != sector_size) {
        throw Corrupt("NTFS boot sector size disagrees with the source logical sector size");
    }
    const auto cluster_field = octet(boot, 13);
    const auto cluster_size = cluster_field > 0x80
        ? power_of_two_size(cluster_field)
        : std::uint64_t{sector_size} * cluster_field;
    if (!std::has_single_bit(cluster_size) || cluster_size < sector_size || cluster_size > 2 * io_size) {
        throw Corrupt("Invalid NTFS cluster size");
    }
    const auto total_sectors = number(boot, 40, 8);
    if (total_sectors == 0 || total_sectors > length / sector_size) {
        throw Corrupt("NTFS volume declared by the boot sector extends outside the source range");
    }
    const auto count = total_sectors / (cluster_size / sector_size);
    const auto mft = number(boot, 48, 8);
    const auto mirror = number(boot, 56, 8);
    if (mft == 0 || mft >= count || mirror == 0 || mirror >= count || mft == mirror) {
        throw Corrupt("Invalid NTFS MFT or MFT mirror cluster");
    }
    const auto record_field = octet(boot, 64);
    const auto record_size = record_field >= 0x80
        ? power_of_two_size(record_field)
        : cluster_size * record_field;
    if (!std::has_single_bit(record_size) || record_size < fixup_stride ||
        record_size > 64 * 1024 || record_size > (count - mft) * cluster_size ||
        record_size > (count - mirror) * cluster_size) {
        throw Corrupt("Invalid or unsupported NTFS FILE record size");
    }
    return {count, cluster_size, mft, mirror, static_cast<std::size_t>(record_size)};
}

struct Record {
    Bytes attributes;
    std::uint16_t sequence;
    unsigned flags;
    std::uint64_t base;
};

std::optional<Record> verify_record(MutableBytes bytes) {
    if (!has_text(bytes, 0, "FILE")) {
        if (zeroed(bytes)) {
            return std::nullopt;
        }
        throw Corrupt("Invalid NTFS FILE record signature");
    }
    const auto usa = static_cast<std::size_t>(number(bytes, 4, 2));
    const auto count = static_cast<std::size_t>(number(bytes, 6, 2));
    const auto first = static_cast<std::size_t>(number(bytes, 20, 2));
    const auto used = static_cast<std::size_t>(number(bytes, 24, 4));
    const auto allocated = number(bytes, 28, 4);
    if (first < 48 || first % 8 != 0 || used > bytes.size() || first > used ||
        used - first < 4 || allocated != bytes.size() || usa < 42 || usa % 2 != 0 ||
        usa > first || usa > fixup_stride - 2 || count != bytes.size() / fixup_stride + 1 ||
        count > (first - usa) / 2 || count > (fixup_stride - 2 - usa) / 2) {
        throw Corrupt("Invalid NTFS FILE record layout or update sequence array");
    }

    const auto marker = number(bytes, usa, 2);
    if (marker == 0) {
        throw Corrupt("Invalid NTFS FILE record update sequence number");
    }
    for (std::size_t index = 1; index < count; ++index) {
        if (number(bytes, index * fixup_stride - 2, 2) != marker) {
            throw Corrupt("NTFS FILE record update sequence mismatch");
        }
    }
    for (std::size_t index = 1; index < count; ++index) {
        const auto tail = index * fixup_stride - 2;
        bytes[tail] = bytes[usa + index * 2];
        bytes[tail + 1] = bytes[usa + index * 2 + 1];
    }
    return Record{bytes.subspan(first, used - first),
                  static_cast<std::uint16_t>(number(bytes, 16, 2)),
                  static_cast<unsigned>(number(bytes, 22, 2)), number(bytes, 32, 8)};
}

struct Attribute {
    std::uint64_t type;
    unsigned flags;
    bool nonresident;
    bool named;
    Bytes bytes;

    Bytes value() const {
        if (nonresident) {
            throw Corrupt("Expected a resident NTFS attribute");
        }
        const auto start = number(bytes, 20, 2);
        const auto length = number(bytes, 16, 4);
        if (start < 24 || start > bytes.size() || length > bytes.size() - start) {
            throw Corrupt("Resident NTFS attribute value is out of bounds");
        }
        return bytes.subspan(static_cast<std::size_t>(start), static_cast<std::size_t>(length));
    }
};

std::vector<Attribute> attributes(const Record& record) {
    auto remaining = record.attributes;
    std::vector<Attribute> result;
    while (remaining.size() >= 4) {
        const auto type = number(remaining, 0, 4);
        if (type == 0xFFFFFFFF) {
            return result;
        }
        if (type == 0 || remaining.size() < 16) {
            break;
        }
        const auto size = static_cast<std::size_t>(number(remaining, 4, 4));
        const auto format = octet(remaining, 8);
        const std::size_t minimum = format == 0 ? 24 : 64;
        if (format > 1 || size < minimum || size > remaining.size() || size % 8 != 0) {
            throw Corrupt("Invalid NTFS attribute type, form, or length");
        }
        const auto name_size = octet(remaining, 9) * 2;
        const auto name_start = number(remaining, 10, 2);
        if (name_size != 0 && (name_start < minimum || name_start > size || name_size > size - name_start)) {
            throw Corrupt("NTFS attribute name is out of bounds");
        }
        result.push_back({type, static_cast<unsigned>(number(remaining, 12, 2)), format != 0,
                          name_size != 0, remaining.first(size)});
        remaining = remaining.subspan(size);
    }
    throw Corrupt("NTFS attribute list has no end marker");
}

struct Run {
    std::uint64_t vcn;
    std::uint64_t lcn;
    std::uint64_t count;
};

struct Stream {
    std::uint64_t size = 0;
    std::uint64_t initialized = 0;
    bool resident = false;
    std::vector<std::byte> value;
    std::vector<Run> runs;
};

std::uint64_t apply_lcn_delta(std::uint64_t lcn, std::uint64_t delta, unsigned bytes) {
    const unsigned bits = bytes * 8;
    if ((delta >> (bits - 1)) != 0) {
        const auto mask = bits == 64 ? std::numeric_limits<std::uint64_t>::max()
                                     : (std::uint64_t{1} << bits) - 1;
        const auto magnitude = ((~delta) & mask) + 1;
        if (magnitude > lcn) {
            throw Corrupt("NTFS runlist cluster delta underflows");
        }
        return lcn - magnitude;
    }
    if (delta > std::numeric_limits<std::uint64_t>::max() - lcn) {
        throw Corrupt("NTFS runlist cluster delta overflows");
    }
    return lcn + delta;
}

std::vector<Run> runlist(Bytes data, std::uint64_t expected, std::uint64_t cluster_count) {
    std::vector<Run> result;
    std::uint64_t vcn = 0;
    std::uint64_t lcn = 0;
    std::size_t offset = 0;
    for (; offset < data.size(); ) {
        const unsigned descriptor = octet(data, offset++);
        if (descriptor == 0) {
            if (vcn != expected) {
                throw Corrupt("NTFS runlist length disagrees with its VCN extent");
            }
            std::vector<std::pair<std::uint64_t, std::uint64_t>> extents;
            extents.reserve(result.size());
            for (const auto& run : result) {
                extents.emplace_back(run.lcn, run.lcn + run.count);
            }
            std::ranges::sort(extents);
            for (std::size_t index = 1; index < extents.size(); ++index) {
                if (extents[index].first < extents[index - 1].second) {
                    throw Corrupt("NTFS runlist refers to overlapping physical clusters");
                }
            }
            return result;
        }
        const unsigned length_bytes = descriptor & 15;
        const unsigned offset_bytes = descriptor >> 4;
        if (length_bytes == 0 || length_bytes > 8 || offset_bytes > 8 ||
            length_bytes + offset_bytes > data.size() - offset) {
            throw Corrupt("Invalid NTFS runlist descriptor");
        }
        if (offset_bytes == 0) {
            throw Unsupported("Sparse NTFS runs are outside this recovery phase");
        }
        const auto count = number(data, offset, length_bytes);
        lcn = apply_lcn_delta(lcn, number(data, offset + length_bytes, offset_bytes), offset_bytes);
        offset += length_bytes + offset_bytes;
        if (count == 0 || count > expected - vcn || lcn >= cluster_count || count > cluster_count - lcn) {
            throw Corrupt("NTFS runlist extent is out of bounds");
        }
        result.push_back({vcn, lcn, count});
        vcn += count;
    }
    throw Corrupt("NTFS runlist has no end marker");
}

const Attribute* data_attribute(const std::vector<Attribute>& list) {
    const Attribute* result = nullptr;
    for (const auto& attribute : list) {
        if (attribute.type == 0x80 && !attribute.named) {
            if (result != nullptr) {
                throw Unsupported("Multiple NTFS unnamed DATA extents require attribute-list support");
            }
            result = &attribute;
        }
    }
    return result;
}

Stream open_stream(const std::vector<Attribute>& list, const Geometry& geometry) {
    for (const auto& item : list) {
        if (item.type == 0x20 || item.type == 0xC0) {
            throw Unsupported("NTFS attribute-list and reparse-point layouts are outside this phase");
        }
    }
    const auto* attribute = data_attribute(list);
    if (attribute == nullptr) {
        throw Unsupported("No unnamed NTFS DATA attribute is available");
    }
    if (attribute->flags != 0) {
        throw Unsupported("Compressed, encrypted, sparse or unknown NTFS DATA flags");
    }
    if (!attribute->nonresident) {
        const auto value = attribute->value();
        return {value.size(), value.size(), true, {value.begin(), value.end()}, {}};
    }
    const auto bytes = attribute->bytes;
    if (number(bytes, 16, 8) != 0) {
        throw Unsupported("NTFS DATA continuation extents are outside this phase");
    }
    if (number(bytes, 34, 2) != 0) {
        throw Unsupported("Compressed NTFS DATA is outside this phase");
    }
    const auto last_vcn = number(bytes, 24, 8);
    const auto mapping = number(bytes, 32, 2);
    const auto allocated = number(bytes, 40, 8);
    const auto size = number(bytes, 48, 8);
    const auto initialized = number(bytes, 56, 8);
    if (mapping < 64 || mapping >= bytes.size() || initialized > size || size > allocated ||
        allocated % geometry.cluster_size != 0 ||
        allocated / geometry.cluster_size > geometry.cluster_count) {
        throw Corrupt("Invalid nonresident NTFS DATA bounds");
    }
    const auto allocated_clusters = allocated / geometry.cluster_size;
    const auto expected_last = allocated_clusters == 0
        ? std::numeric_limits<std::uint64_t>::max()
        : allocated_clusters - 1;
    if (last_vcn != expected_last) {
        throw Corrupt("NTFS DATA cluster allocation disagrees with its last VCN");
    }
    return {size, initialized, false, {},
            runlist(bytes.subspan(static_cast<std::size_t>(mapping)), allocated_clusters,
                    geometry.cluster_count)};
}

void append_utf8(std::string& text, std::uint32_t code) {
    if (code < 0x80) {
        text += static_cast<char>(code);
        return;
    }
    const unsigned count = code < 0x800 ? 2 : (code < 0x10000 ? 3 : 4);
    constexpr std::array<unsigned, 5> prefix{0, 0, 0xC0, 0xE0, 0xF0};
    text += static_cast<char>(prefix[count] | (code >> ((count - 1) * 6)));
    for (unsigned index = count - 1; index > 0; --index) {
        text += static_cast<char>(0x80 | ((code >> ((index - 1) * 6)) & 0x3F));
    }
}

std::string decode_name(Bytes text) {
    std::string name;
    for (std::size_t offset = 0; offset < text.size(); offset += 2) {
        auto code = static_cast<std::uint32_t>(number(text, offset, 2));
        if (code >= 0xD800 && code <= 0xDBFF && offset + 2 < text.size()) {
            const auto second = static_cast<std::uint32_t>(number(text, offset + 2, 2));
            if (second >= 0xDC00 && second <= 0xDFFF) {
                code = 0x10000 + ((code - 0xD800) << 10) + (second - 0xDC00);
                offset += 2;
            }
        }
        if (code == 0 || (code >= 0xD800 && code <= 0xDFFF)) {
            code = 0xFFFD;
        }
        append_utf8(name, code);
    }
    return name;
}

struct Name {
    std::string text;
    std::uint64_t parent;
};

std::optional<Name> preferred_name(const std::vector<Attribute>& list) {
    std::optional<Name> best;
    unsigned best_rank = 0;
    for (const auto& attribute : list) {
        if (attribute.type != 0x30 || attribute.nonresident || attribute.named) {
            continue;
        }
        const auto value = attribute.value();
        if (value.size() < 66) {
            continue;
        }
        const auto count = octet(value, 64);
        const auto kind = octet(value, 65);
        constexpr std::array<unsigned, 4> rank{2, 3, 1, 3};
        if (kind >= rank.size() || rank[kind] <= best_rank ||
            count == 0 || count * 2 > value.size() - 66) {
            continue;
        }
        best_rank = rank[kind];
        best = Name{decode_name(value.subspan(66, count * 2)), number(value, 0, 8)};
    }
    return best;
}

struct Candidate {
    NtfsDeletedFile file;
    std::optional<Stream> stream;
};

} // namespace

class NtfsVolume::Impl {
public:
    Impl(Reader& source, std::uint64_t offset, std::uint64_t length)
        : source_(source), offset_(offset), geometry_(boot_geometry(source, offset, length)) {
        try {
            mft_ = bootstrap(geometry_.mft_lcn);
        } catch (const std::runtime_error& error) {
            const std::string primary_error = error.what();
            try {
                mft_ = bootstrap(geometry_.mirror_lcn);
            } catch (const std::runtime_error& mirror_error) {
                throw Corrupt("$MFT bootstrap failed: " + primary_error + "; $MFTMirr: " + mirror_error.what());
            }
            diagnostics_.push_back("$MFT bootstrap used $MFTMirr: " + primary_error);
        }
        record_count_ = mft_.initialized / geometry_.record_size;
        refresh_bitmap();
        if (!bitmap_error_.empty()) {
            diagnostics_.push_back("$Bitmap unavailable: " + bitmap_error_);
        }
    }

    const std::vector<std::string>& diagnostics() const noexcept { return diagnostics_; }

    NtfsSummary scan(const std::function<bool(const NtfsDeletedFile&)>& visitor,
                     const std::function<void(const NtfsSummary&, std::uint64_t)>& progress) {
        NtfsSummary summary;
        const auto total = record_count_ - std::min(record_count_, first_user_record);
        if (progress) {
            progress(summary, total);
        }
        const auto per_batch = io_size / geometry_.record_size;
        std::vector<std::byte> storage(io_size);
        for (auto first = first_user_record; first < record_count_;) {
            const auto count = std::min<std::uint64_t>(per_batch, record_count_ - first);
            const auto batch_size = static_cast<std::size_t>(count) * geometry_.record_size;
            const auto batch = MutableBytes{storage}.first(batch_size);
            bool filled = true;
            try {
                read_stream(mft_, first * geometry_.record_size, batch);
            } catch (const std::runtime_error&) {
                // Isolate unreadable records and continue scanning the other records.
                filled = false;
            }
            for (std::uint64_t index = 0; index < count; ++index) {
                const auto id = first + index;
                auto record = batch.subspan(static_cast<std::size_t>(index) * geometry_.record_size,
                                            geometry_.record_size);
                ++summary.scanned;
                std::optional<Record> verified;
                try {
                    if (!filled) {
                        read_stream(mft_, id * geometry_.record_size, record);
                    }
                    verified = verify_record(record);
                } catch (const std::runtime_error&) {
                    ++summary.unreadable;
                    continue;
                }
                if (verified && is_deleted(*verified)) {
                    ++summary.deleted;
                    if (!visitor(inspect(id, *verified).file)) {
                        if (progress) {
                            progress(summary, total);
                        }
                        return summary;
                    }
                }
            }
            first += count;
            if (progress) {
                progress(summary, total);
            }
        }
        return summary;
    }

    NtfsDeletedFile deleted_file(std::uint64_t id) {
        return lookup(id).file;
    }

    void read_file(std::uint64_t id, const std::function<void(Bytes)>& sink,
                   const NtfsDeletedFile* expected = nullptr) {
        // Never reuse bitmap pages from a previous scan when extracting a file.
        refresh_bitmap();
        const auto candidate = lookup(id);
        if (expected != nullptr && (candidate.file.sequence != expected->sequence ||
            candidate.file.size != expected->size || candidate.file.name != expected->name ||
            candidate.file.path != expected->path)) {
            throw std::runtime_error("NTFS record metadata changed after it was selected");
        }
        if (candidate.file.status != NtfsRecoveryStatus::ready) {
            throw std::runtime_error("NTFS record " + std::to_string(id) + ": " + candidate.file.detail);
        }
        const auto& stream = *candidate.stream;
        if (stream.resident) {
            if (!stream.value.empty()) {
                sink(stream.value);
            }
            return;
        }
        std::vector<std::byte> buffer(io_size);
        for (std::uint64_t offset = 0; offset < stream.size;) {
            const auto size = static_cast<std::size_t>(std::min<std::uint64_t>(io_size, stream.size - offset));
            const auto bytes = MutableBytes{buffer}.first(size);
            read_stream(stream, offset, bytes);
            sink(bytes);
            offset += size;
        }
    }

private:
    static bool is_deleted(const Record& record) {
        // Preinitialized MFT slots have a FILE header and an immediate end marker.
        return (record.flags & 3) == 0 && record.base == 0 &&
               number(record.attributes, 0, 4) != 0xFFFFFFFF;
    }

    Stream bootstrap(std::uint64_t lcn) {
        std::vector<std::byte> buffer(geometry_.record_size);
        source_.read(offset_ + lcn * geometry_.cluster_size, buffer);
        const auto record = verify_record(buffer);
        if (!record || (record->flags & 3) != 1 || record->base != 0 || record->sequence == 0) {
            throw Corrupt("Invalid $MFT record");
        }
        auto stream = open_stream(attributes(*record), geometry_);
        if (stream.resident || stream.runs.empty() || stream.runs.front().lcn != geometry_.mft_lcn ||
            stream.runs.front().count * geometry_.cluster_size < geometry_.record_size ||
            stream.initialized < 7 * geometry_.record_size ||
            stream.initialized % geometry_.record_size != 0 || stream.size % geometry_.record_size != 0 ||
            stream.initialized / geometry_.record_size > record_id_mask + 1) {
            throw Corrupt("Invalid $MFT DATA mapping or length");
        }
        return stream;
    }

    void read_stream(const Stream& stream, std::uint64_t position, MutableBytes output) {
        if (position > stream.size || output.size() > stream.size - position) {
            throw Corrupt("NTFS stream read is out of bounds");
        }
        if (stream.resident) {
            const auto bytes = Bytes{stream.value}.subspan(static_cast<std::size_t>(position), output.size());
            std::ranges::copy(bytes, output.begin());
            return;
        }
        while (!output.empty() && position < stream.initialized) {
            const auto cluster = position / geometry_.cluster_size;
            const auto in_cluster = position % geometry_.cluster_size;
            const auto next = std::ranges::upper_bound(stream.runs, cluster, {}, &Run::vcn);
            if (next == stream.runs.begin()) {
                throw Corrupt("NTFS stream has no run covering the requested VCN");
            }
            const auto& run = *(next - 1);
            const auto in_run = cluster - run.vcn;
            if (in_run >= run.count) {
                throw Corrupt("NTFS stream has a run gap");
            }
            const auto remaining_run = (run.count - in_run) * geometry_.cluster_size - in_cluster;
            const auto size = static_cast<std::size_t>(std::min({std::uint64_t{output.size()}, remaining_run,
                                                                stream.initialized - position}));
            const auto physical = (run.lcn + in_run) * geometry_.cluster_size + in_cluster;
            source_.read(offset_ + physical, output.first(size));
            output = output.subspan(size);
            position += size;
        }
        // Bytes beyond the initialized data size are logically zero in an NTFS stream.
        std::ranges::fill(output, std::byte{});
    }

    void read_record(std::uint64_t id, MutableBytes buffer) {
        if (id >= record_count_) {
            throw Corrupt("Requested NTFS record is outside the initialized MFT");
        }
        read_stream(mft_, id * geometry_.record_size, buffer);
    }

    void refresh_bitmap() {
        bitmap_.reset();
        bitmap_page_start_.reset();
        bitmap_error_.clear();
        try {
            std::vector<std::byte> buffer(geometry_.record_size);
            read_record(6, buffer);
            const auto record = verify_record(buffer);
            if (!record || (record->flags & 3) != 1 || record->base != 0 || record->sequence == 0) {
                throw Corrupt("Invalid $Bitmap FILE record");
            }
            auto stream = open_stream(attributes(*record), geometry_);
            const auto required = (geometry_.cluster_count + 7) / 8;
            if (stream.initialized < required) {
                throw Corrupt("$Bitmap does not cover every NTFS volume cluster");
            }
            bitmap_ = std::move(stream);
        } catch (const std::runtime_error& error) {
            bitmap_error_ = error.what();
        }
    }

    bool allocated_cluster_in(const Run& run) {
        // Every bit in a cluster extent must be clear. The page cache is bounded
        // and avoids rereading hot ranges when multiple records use nearby data.
        const auto last_bit = run.lcn + run.count - 1;
        const auto last_byte = last_bit / 8;
        for (auto position = run.lcn / 8; position <= last_byte;) {
            const auto page_start = position - position % bitmap_page_size;
            if (bitmap_page_start_ != page_start) {
                const auto size = static_cast<std::size_t>(std::min<std::uint64_t>(
                    bitmap_page_size, bitmap_->initialized - page_start));
                bitmap_page_start_.reset();
                bitmap_page_.resize(size);
                read_stream(*bitmap_, page_start, bitmap_page_);
                bitmap_page_start_ = page_start;
            }
            const auto page_end = std::min(page_start + bitmap_page_.size(), last_byte + 1);
            for (; position < page_end; ++position) {
                unsigned mask = 0xFF;
                if (position == run.lcn / 8) {
                    mask &= 0xFFu << (run.lcn % 8);
                }
                if (position == last_byte) {
                    mask &= 0xFFu >> (7 - last_bit % 8);
                }
                if ((octet(bitmap_page_, static_cast<std::size_t>(position - page_start)) & mask) != 0) {
                    return true;
                }
            }
        }
        return false;
    }

    void set_status(Candidate& candidate) {
        if (!candidate.stream->runs.empty()) {
            if (!bitmap_) {
                candidate.file.status = NtfsRecoveryStatus::allocation_unknown;
                candidate.file.detail = "$Bitmap is unavailable: " + bitmap_error_;
                return;
            }
            try {
                for (const auto& run : candidate.stream->runs) {
                    if (allocated_cluster_in(run)) {
                        candidate.file.status = NtfsRecoveryStatus::reallocated;
                        candidate.file.detail = "At least one data cluster is allocated in $Bitmap";
                        return;
                    }
                }
            } catch (const std::runtime_error& error) {
                candidate.file.status = NtfsRecoveryStatus::allocation_unknown;
                candidate.file.detail = "Cannot read $Bitmap: " + std::string{error.what()};
                return;
            }
        }
        candidate.file.status = NtfsRecoveryStatus::ready;
        candidate.file.detail = candidate.stream->resident ? "Resident DATA bytes are present in the FILE record"
            : "DATA runs have no allocated clusters in $Bitmap";
    }

    std::optional<Name> directory(std::uint64_t reference) {
        if (const auto found = parents_.find(reference); found != parents_.end()) {
            return found->second;
        }
        std::optional<Name> result;
        try {
            const auto id = reference & record_id_mask;
            const auto sequence = reference >> 48;
            std::vector<std::byte> buffer(geometry_.record_size);
            read_record(id, buffer);
            const auto record = verify_record(buffer);
            if (record && (record->flags & 2) != 0 && record->base == 0 &&
                sequence != 0 && record->sequence == sequence) {
                result = id == 5 ? std::optional{Name{{}, 0}} : preferred_name(attributes(*record));
            }
        } catch (const std::runtime_error&) {
            // A damaged or reused parent must never supply a path for a deleted file.
        }
        if (parents_.size() >= 4096) {
            parents_.clear();
        }
        parents_.emplace(reference, result);
        return result;
    }

    static bool safe_component(const std::string& name) {
        return !name.empty() && name != "." && name != ".." &&
               name.find_first_of("/\\") == std::string::npos;
    }

    std::string path(const Name& name) {
        if (!safe_component(name.text)) {
            return {};
        }
        std::vector<std::string> components{name.text};
        auto parent = name.parent;
        std::vector<std::uint64_t> seen;
        for (std::size_t depth = 0; depth < 128; ++depth) {
            if (std::ranges::find(seen, parent) != seen.end()) {
                return {};
            }
            seen.push_back(parent);
            const auto entry = directory(parent);
            if (!entry) {
                return {};
            }
            if ((parent & record_id_mask) == 5) {
                std::string full;
                for (auto component = components.rbegin(); component != components.rend(); ++component) {
                    full += '/';
                    full += *component;
                }
                return full;
            }
            if (!safe_component(entry->text)) {
                return {};
            }
            components.push_back(entry->text);
            parent = entry->parent;
        }
        return {};
    }

    Candidate inspect(std::uint64_t id, const Record& record) {
        Candidate candidate;
        candidate.file.record_id = id;
        candidate.file.sequence = record.sequence;
        try {
            if (record.sequence == 0) {
                throw Corrupt("Deleted NTFS FILE record has no sequence number");
            }
            const auto list = attributes(record);
            if (const auto named = preferred_name(list)) {
                candidate.file.name = named->text;
                candidate.file.path = path(*named);
            }
            const auto* data = data_attribute(list);
            if (data != nullptr) {
                candidate.file.size = data->nonresident ? number(data->bytes, 48, 8) : data->value().size();
            }
            for (const auto& attribute : list) {
                if (attribute.type == 0x10 && !attribute.nonresident) {
                    const auto value = attribute.value();
                    if (value.size() >= 36 && (number(value, 32, 4) & 0x4E00) != 0) {
                        throw Unsupported("Sparse, reparse, compressed or encrypted NTFS file");
                    }
                }
            }
            candidate.stream = open_stream(list, geometry_);
            set_status(candidate);
        } catch (const Unsupported& error) {
            candidate.file.status = NtfsRecoveryStatus::unsupported;
            candidate.file.detail = error.what();
        } catch (const Corrupt& error) {
            candidate.file.status = NtfsRecoveryStatus::corrupt;
            candidate.file.detail = error.what();
        }
        return candidate;
    }

    Candidate lookup(std::uint64_t id) {
        if (id < first_user_record) {
            throw Corrupt("NTFS system records are excluded from deleted-file recovery");
        }
        std::vector<std::byte> buffer(geometry_.record_size);
        read_record(id, buffer);
        const auto record = verify_record(buffer);
        if (!record || !is_deleted(*record)) {
            throw Corrupt("Requested NTFS record does not identify a deleted regular base file");
        }
        return inspect(id, *record);
    }

    Reader& source_;
    std::uint64_t offset_;
    Geometry geometry_;
    Stream mft_;
    std::uint64_t record_count_ = 0;
    std::optional<Stream> bitmap_;
    std::string bitmap_error_;
    std::optional<std::uint64_t> bitmap_page_start_;
    std::vector<std::byte> bitmap_page_;
    std::unordered_map<std::uint64_t, std::optional<Name>> parents_;
    std::vector<std::string> diagnostics_;
};

NtfsVolume::NtfsVolume(Reader& source, std::uint64_t offset, std::uint64_t length)
    : impl_(std::make_unique<Impl>(source, offset, length)) {}

NtfsVolume::~NtfsVolume() = default;

NtfsSummary NtfsVolume::scan_deleted(
    const std::function<bool(const NtfsDeletedFile&)>& visitor,
    const std::function<void(const NtfsSummary&, std::uint64_t total)>& progress) {
    return impl_->scan(visitor, progress);
}

NtfsDeletedFile NtfsVolume::deleted_file(std::uint64_t record_id) {
    return impl_->deleted_file(record_id);
}

void NtfsVolume::read_file(std::uint64_t record_id, const std::function<void(Bytes)>& sink) {
    impl_->read_file(record_id, sink);
}

void NtfsVolume::read_file(const NtfsDeletedFile& expected, const std::function<void(Bytes)>& sink) {
    impl_->read_file(expected.record_id, sink, &expected);
}

const std::vector<std::string>& NtfsVolume::diagnostics() const noexcept {
    return impl_->diagnostics();
}

} // namespace recovery
