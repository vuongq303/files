#include "recovery/imaging.hpp"

#include "recovery/image_file.hpp"
#include "recovery/reader.hpp"
#include "recovery/sha256.hpp"

#include <algorithm>
#include <array>
#include <charconv>
#include <limits>
#include <optional>
#include <span>
#include <stdexcept>
#include <string_view>
#include <vector>

namespace recovery {
namespace {

using Bytes = std::span<const std::byte>;
using MutableBytes = std::span<std::byte>;
using Cancellation = std::function<void()>;
using Progress = std::function<void(std::uint64_t, std::uint64_t)>;

constexpr std::size_t block_size = 4 * 1024 * 1024;
constexpr std::size_t state_buffer_size = 64 * 1024;
constexpr std::size_t max_line_size = 512 * 1024;
constexpr unsigned retry_limit = 10;

void check_cancel(const Cancellation& cancel) {
    if (cancel) {
        cancel();
    }
}

void notify(const Progress& progress, std::uint64_t bytes, std::uint64_t size) {
    if (progress) {
        progress(bytes, size);
    }
}

std::string digest(Bytes bytes) {
    Sha256 hash;
    hash.update(bytes);
    return hash.hex_digest();
}

Bytes byte_view(std::string_view text) {
    return std::as_bytes(std::span{text});
}

std::string digest(std::string_view text) {
    return digest(byte_view(text));
}

bool valid_digest(std::string_view digest_text) {
    return digest_text.size() == 64 && std::ranges::all_of(digest_text, [](char value) {
        return (value >= '0' && value <= '9') || (value >= 'a' && value <= 'f');
    });
}

std::uint64_t count_sectors(std::uint64_t bytes, std::uint32_t sector) {
    return bytes / sector + (bytes % sector != 0 ? 1 : 0);
}

bool try_read(Reader& source, std::uint64_t offset, MutableBytes output, const Cancellation& cancel) {
    check_cancel(cancel);
    try {
        source.read(offset, output);
        return true;
    } catch (const std::runtime_error&) {
        return false;
    }
}

using Samples = std::array<std::string, 3>;

Samples fingerprint(Reader& source, const Cancellation& cancel) {
    const auto bytes = source.size();
    const auto sector = source.sector_size();
    const auto sectors = count_sectors(bytes, sector);
    Samples hashes{"-", "-", "-"};
    const std::array<std::uint64_t, 3> positions{0, sectors / 2, sectors - 1};
    std::vector<std::byte> buffer(sector);
    for (std::size_t index = 0; index < positions.size(); ++index) {
        if (index > 0 && positions[index] == positions[index - 1]) {
            hashes[index] = hashes[index - 1];
            continue;
        }
        const auto offset = positions[index] * sector;
        const auto length = static_cast<std::size_t>(std::min<std::uint64_t>(sector, bytes - offset));
        const auto sample = MutableBytes{buffer}.first(length);
        if (try_read(source, offset, sample, cancel)) {
            hashes[index] = digest(sample);
        }
    }
    return hashes;
}

struct Range {
    std::uint64_t first;
    std::uint64_t count;
};

void copy_from_source(Reader& source, std::uint64_t offset, MutableBytes output,
                      unsigned retries, const Cancellation& cancel, std::vector<Range>& bad) {
    if (try_read(source, offset, output, cancel)) {
        return;
    }
    const auto sector = source.sector_size();
    if (output.size() > sector) {
        const auto first = static_cast<std::size_t>(count_sectors(output.size(), sector) / 2) * sector;
        copy_from_source(source, offset, output.first(first), retries, cancel, bad);
        copy_from_source(source, offset + first, output.subspan(first), retries, cancel, bad);
        return;
    }
    for (unsigned attempt = 0; attempt < retries; ++attempt) {
        if (try_read(source, offset, output, cancel)) {
            return;
        }
    }
    std::ranges::fill(output, std::byte{});
    const auto lba = offset / sector;
    if (!bad.empty() && bad.back().first + bad.back().count == lba) {
        ++bad.back().count;
    } else {
        bad.push_back({lba, 1});
    }
}

std::string format_ranges(const std::vector<Range>& ranges) {
    if (ranges.empty()) {
        return "-";
    }
    std::string result;
    for (const auto& range : ranges) {
        if (!result.empty()) {
            result += ',';
        }
        result += std::to_string(range.first) + ':' + std::to_string(range.count);
    }
    return result;
}

[[noreturn]] void bad_state(std::string_view message) {
    throw std::runtime_error("Image state: " + std::string(message));
}

std::uint64_t parse_number(std::string_view text) {
    std::uint64_t value = 0;
    if (text.empty()) {
        bad_state("missing decimal value");
    }
    const auto last = text.data() + text.size();
    const auto parsed = std::from_chars(text.data(), last, value);
    if (parsed.ec != std::errc{} || parsed.ptr != last) {
        bad_state("invalid decimal value");
    }
    return value;
}

void append_row(ImageFile& journal, std::uint64_t& position, std::string body) {
    const auto hash = digest(body);
    body += '\t';
    body += hash;
    body += '\n';
    if (body.size() > max_line_size || body.size() > std::numeric_limits<std::uint64_t>::max() - position) {
        throw std::runtime_error("Image checkpoint row exceeds the supported size");
    }
    journal.write(position, byte_view(body));
    journal.flush();
    position += body.size();
}

class JournalReader {
public:
    explicit JournalReader(ImageFile& file) : file_(file), size_(file.size()), storage_(state_buffer_size) {}

    // EOF without a final newline is a possible interrupted append.
    bool next(std::string& line) {
        line.clear();
        while (position_ < size_) {
            if (buffer_position_ == buffer_size_) {
                buffer_size_ = static_cast<std::size_t>(std::min<std::uint64_t>(storage_.size(), size_ - position_));
                file_.read(position_, std::as_writable_bytes(std::span{storage_}).first(buffer_size_));
                buffer_position_ = 0;
            }
            const auto remaining = std::string_view{storage_.data() + buffer_position_, buffer_size_ - buffer_position_};
            const auto newline = remaining.find('\n');
            const auto part = remaining.substr(0, newline);
            if (part.size() >= max_line_size - line.size()) {
                bad_state("checkpoint row is too large");
            }
            line.append(part);
            const auto consumed = part.size() + (newline == std::string_view::npos ? 0 : 1);
            buffer_position_ += consumed;
            position_ += consumed;
            if (newline != std::string_view::npos) {
                return true;
            }
        }
        return false;
    }

    std::uint64_t position() const noexcept { return position_; }

private:
    ImageFile& file_;
    std::uint64_t size_;
    std::vector<char> storage_;
    std::uint64_t position_ = 0;
    std::size_t buffer_size_ = 0;
    std::size_t buffer_position_ = 0;
};

std::vector<std::string_view> row_fields(std::string_view line) {
    const auto checksum_at = line.rfind('\t');
    if (checksum_at == std::string_view::npos || !valid_digest(line.substr(checksum_at + 1)) ||
        digest(line.substr(0, checksum_at)) != line.substr(checksum_at + 1)) {
        bad_state("checkpoint row checksum mismatch");
    }
    auto body = line.substr(0, checksum_at);
    std::vector<std::string_view> result;
    for (;;) {
        const auto separator = body.find('\t');
        result.push_back(body.substr(0, separator));
        if (separator == std::string_view::npos) {
            return result;
        }
        if (result.size() >= 9) {
            bad_state("too many checkpoint fields");
        }
        body.remove_prefix(separator + 1);
    }
}

void validate_header(const std::vector<std::string_view>& fields, Reader& source,
                     std::string_view tag_hash, const Samples& samples) {
    if (fields.size() != 9 || fields[0] != "H" || fields[1] != "1") {
        bad_state("unsupported or invalid header");
    }
    if (parse_number(fields[2]) != source.size() || parse_number(fields[3]) != source.sector_size() ||
        parse_number(fields[4]) != block_size || fields[5] != tag_hash) {
        bad_state("source size, sector size or source identifier changed");
    }
    bool matched_sample = false;
    for (std::size_t index = 0; index < samples.size(); ++index) {
        const auto recorded = fields[6 + index];
        if (recorded == "-") {
            continue;
        }
        if (!valid_digest(recorded) || recorded != samples[index]) {
            bad_state("source fingerprint changed or an earlier sample cannot be read");
        }
        matched_sample = true;
    }
    if (!matched_sample) {
        bad_state("cannot resume without a previously readable source fingerprint sample");
    }
}

std::uint64_t validate_bad_ranges(std::string_view text, std::uint64_t position, Bytes bytes,
                                  std::uint32_t sector) {
    if (text == "-") {
        return 0;
    }
    const auto chunk_first = position / sector;
    const auto chunk_end = chunk_first + count_sectors(bytes.size(), sector);
    auto previous_end = chunk_first;
    std::uint64_t bad_count = 0;
    for (;;) {
        const auto comma = text.find(',');
        const auto field = text.substr(0, comma);
        const auto colon = field.find(':');
        if (colon == std::string_view::npos) {
            bad_state("invalid bad sector range");
        }
        const auto lba = parse_number(field.substr(0, colon));
        const auto count = parse_number(field.substr(colon + 1));
        if (lba < previous_end || lba >= chunk_end || count == 0 || count > chunk_end - lba) {
            bad_state("bad sector range overlaps or is outside its chunk");
        }
        const auto start = (lba - chunk_first) * sector;
        const auto size = std::min<std::uint64_t>(count * sector, bytes.size() - start);
        if (!std::ranges::all_of(bytes.subspan(static_cast<std::size_t>(start), static_cast<std::size_t>(size)),
                                  [](std::byte value) { return value == std::byte{}; })) {
            bad_state("bad sector range does not match the zero-filled bytes in the RAW image");
        }
        previous_end = lba + count;
        bad_count += count;
        if (comma == std::string_view::npos) {
            return bad_count;
        }
        text.remove_prefix(comma + 1);
    }
}

struct Checkpoint {
    std::uint64_t position = 0;
    std::uint64_t bad_count = 0;
    std::uint64_t journal_end = 0;
    Sha256 whole_hash;
    bool complete = false;
};

Checkpoint validate_resume(Reader& source, ImageFile& raw, ImageFile& journal, MutableBytes buffer,
                           std::string_view tag_hash, const Samples& samples, const Cancellation& cancel) {
    JournalReader rows(journal);
    std::string line;
    if (!rows.next(line)) {
        bad_state("missing or incomplete header");
    }
    validate_header(row_fields(line), source, tag_hash, samples);

    Checkpoint state;
    state.journal_end = rows.position();
    const auto source_size = source.size();
    const auto raw_size = raw.size();
    const auto journal_size = journal.size();
    while (rows.next(line)) {
        check_cancel(cancel);
        const auto row = row_fields(line);
        if (row[0] == "C") {
            if (row.size() != 4 || state.position != source_size || parse_number(row[1]) != source_size ||
                parse_number(row[2]) != state.bad_count || row[3] != state.whole_hash.hex_digest() ||
                rows.position() != journal_size || raw_size != source_size) {
                bad_state("completion record does not match the RAW image or has trailing data");
            }
            state.complete = true;
            state.journal_end = rows.position();
            return state;
        }

        if (row.size() != 5 || row[0] != "D" || parse_number(row[1]) != state.position ||
            state.position >= source_size) {
            bad_state("unexpected checkpoint record or offset");
        }
        const auto bytes = std::min<std::uint64_t>(block_size, source_size - state.position);
        if (parse_number(row[2]) != bytes || state.position > raw_size || bytes > raw_size - state.position) {
            bad_state("checkpoint length does not match the RAW image");
        }
        const auto chunk = buffer.first(static_cast<std::size_t>(bytes));
        raw.read(state.position, chunk);
        if (!valid_digest(row[3]) || digest(chunk) != row[3]) {
            bad_state("committed RAW chunk checksum mismatch at byte " + std::to_string(state.position));
        }
        state.bad_count += validate_bad_ranges(row[4], state.position, chunk, source.sector_size());
        state.whole_hash.update(chunk);
        state.position += bytes;
        state.journal_end = rows.position();
    }

    if (raw_size < state.position || raw_size > source_size || raw_size - state.position > block_size) {
        bad_state("uncommitted RAW tail exceeds the next acquisition chunk");
    }
    return state;
}

} // namespace

std::filesystem::path image_state_path(const std::filesystem::path& image) {
    auto path = image;
    path += ".recovery-state.tsv";
    return path;
}

ImageResult create_raw_image(Reader& source, const std::filesystem::path& out,
                            const ImageOptions& options, const Cancellation& cancel,
                            const Progress& progress) {
    const auto sector = source.sector_size();
    if (sector != 512 && sector != 4096) {
        throw std::invalid_argument("Imaging requires a logical sector size of 512 or 4096 bytes");
    }
    if (options.retries > retry_limit) {
        throw std::invalid_argument("Imaging supports at most 10 retries per unreadable sector");
    }
    const auto size = source.size();
    if (size == 0) {
        throw std::invalid_argument("Cannot acquire a RAW image from an empty source");
    }
    if (size > std::numeric_limits<std::uint64_t>::max() / 8) {
        throw std::invalid_argument("Source exceeds the SHA-256 length limit");
    }
    const auto state_path = image_state_path(out);
    if (out.empty() || out.filename().empty()) {
        throw std::invalid_argument("Missing RAW image filename");
    }

    check_cancel(cancel);
    const auto tag_hash = digest(options.source_tag);
    const auto samples = fingerprint(source, cancel);
    check_cancel(cancel);

    std::vector<std::byte> buffer(block_size);
    ImageFile raw(out, options.resume);
    std::optional<ImageFile> journal_file;
    try {
        journal_file.emplace(state_path, options.resume);
    } catch (...) {
        if (!options.resume) {
            raw.discard_new();
        }
        throw;
    }
    auto& journal = *journal_file;

    Checkpoint state;
    if (options.resume) {
        state = validate_resume(source, raw, journal, buffer, tag_hash, samples, cancel);
        if (state.complete) {
            notify(progress, state.position, size);
            check_cancel(cancel);
            return {state.position, state.bad_count, state.whole_hash.hex_digest()};
        }
        check_cancel(cancel);
        if (raw.size() != state.position) {
            raw.truncate(state.position);
            raw.flush();
        }
        if (journal.size() != state.journal_end) {
            journal.truncate(state.journal_end);
            journal.flush();
        }
    } else {
        try {
            const auto header = "H\t1\t" + std::to_string(size) + '\t' + std::to_string(sector) + '\t' +
                                std::to_string(block_size) + '\t' + tag_hash + '\t' + samples[0] + '\t' +
                                samples[1] + '\t' + samples[2];
            append_row(journal, state.journal_end, header);
        } catch (...) {
            journal.discard_new();
            raw.discard_new();
            throw;
        }
    }

    notify(progress, state.position, size);
    while (state.position < size) {
        check_cancel(cancel);
        const auto bytes = static_cast<std::size_t>(std::min<std::uint64_t>(block_size, size - state.position));
        const auto chunk = MutableBytes{buffer}.first(bytes);
        std::vector<Range> bad;
        copy_from_source(source, state.position, chunk, options.retries, cancel, bad);
        const auto acquired_hash = digest(chunk);
        check_cancel(cancel);
        raw.write(state.position, chunk);
        raw.flush();
        raw.read(state.position, chunk);
        if (digest(chunk) != acquired_hash) {
            throw std::runtime_error("RAW image differs after read-back at byte " + std::to_string(state.position));
        }
        state.whole_hash.update(chunk);
        append_row(journal, state.journal_end, "D\t" + std::to_string(state.position) + '\t' +
                   std::to_string(bytes) + '\t' + acquired_hash + '\t' + format_ranges(bad));
        state.position += bytes;
        for (const auto& range : bad) {
            state.bad_count += range.count;
        }
        notify(progress, state.position, size);
    }
    check_cancel(cancel);
    const auto whole_hash = state.whole_hash.hex_digest();
    append_row(journal, state.journal_end, "C\t" + std::to_string(state.position) + '\t' +
               std::to_string(state.bad_count) + '\t' + whole_hash);
    return {state.position, state.bad_count, whole_hash};
}

} // namespace recovery
