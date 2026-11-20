#pragma once

#include <cstdint>
#include <filesystem>
#include <functional>
#include <memory>
#include <string>

namespace recovery {

class NtfsVolume;
class OutputDirectory;
struct NtfsDeletedFile;

enum class SessionRecoveryStatus { extracted, partial, failed, skipped };

struct SessionRecoveryResult {
    std::uint64_t record_id = 0;
    std::uint64_t bytes = 0;
    std::filesystem::path relative_path;
    std::string sha256;
    std::string detail;
    SessionRecoveryStatus status = SessionRecoveryStatus::failed;
};

class SessionRecovery final {
public:
    // Use a resolved existing path verified to be on storage distinct from the source.
    explicit SessionRecovery(const std::filesystem::path& checked_destination);
    explicit SessionRecovery(const OutputDirectory& checked_destination);
    ~SessionRecovery();

    [[nodiscard]] const std::filesystem::path& root() const noexcept;
    [[nodiscard]] const OutputDirectory& directory() const noexcept;
    [[nodiscard]] SessionRecoveryResult recover(
        NtfsVolume& volume, const NtfsDeletedFile& file,
        const std::function<void()>& cancel = {},
        const std::function<void(std::uint64_t written, std::uint64_t total)>& progress = {});

private:
    class Impl;
    std::unique_ptr<Impl> impl_;
};

} // namespace recovery
