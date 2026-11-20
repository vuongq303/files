#pragma once

#include <cstddef>
#include <cstdint>
#include <functional>
#include <memory>
#include <span>
#include <string>
#include <vector>

namespace recovery {

class Reader;

enum class NtfsRecoveryStatus { ready, reallocated, allocation_unknown, unsupported, corrupt };

struct NtfsDeletedFile {
    std::uint64_t record_id = 0;
    std::uint16_t sequence = 0;
    std::string name;
    std::string path;
    std::uint64_t size = 0;
    NtfsRecoveryStatus status = NtfsRecoveryStatus::corrupt;
    std::string detail;
};

struct NtfsSummary {
    std::uint64_t scanned = 0;
    std::uint64_t deleted = 0;
    std::uint64_t unreadable = 0;
};

class NtfsVolume {
public:
    NtfsVolume(Reader& source, std::uint64_t offset, std::uint64_t length);
    ~NtfsVolume();

    [[nodiscard]] NtfsSummary scan_deleted(
        const std::function<bool(const NtfsDeletedFile&)>& visitor,
        const std::function<void(const NtfsSummary&, std::uint64_t total)>& progress = {});
    [[nodiscard]] NtfsDeletedFile deleted_file(std::uint64_t record_id);
    void read_file(std::uint64_t record_id, const std::function<void(std::span<const std::byte>)>& sink);
    void read_file(const NtfsDeletedFile& expected, const std::function<void(std::span<const std::byte>)>& sink);
    [[nodiscard]] const std::vector<std::string>& diagnostics() const noexcept;

private:
    class Impl;
    std::unique_ptr<Impl> impl_;
};

} // namespace recovery
