#include "recovery/session_recovery.hpp"

#include "recovery/destination.hpp"
#include "recovery/ntfs.hpp"
#include "recovery/sha256.hpp"

#include <algorithm>
#include <chrono>
#include <optional>
#include <set>
#include <stdexcept>
#include <string_view>
#include <system_error>
#include <vector>

namespace recovery {
namespace {

namespace fs = std::filesystem;
constexpr std::size_t max_component_size = 220;
constexpr unsigned name_attempts = 1024;

fs::path native_path(std::string_view text)
{
    return fs::path(std::u8string(text.begin(), text.end()));
}

std::string utf8_text(const fs::path& path)
{
    const auto text = path.u8string();
    return {text.begin(), text.end()};
}

bool reserved_device_name(std::string_view name)
{
    auto stem = name.substr(0, name.find('.'));
    while (!stem.empty() && stem.back() == ' ') {
        stem.remove_suffix(1);
    }
    std::string upper(stem);
    std::ranges::transform(upper, upper.begin(), [](char value) {
        return value >= 'a' && value <= 'z' ? static_cast<char>(value - 'a' + 'A') : value;
    });
    if (upper == "CON" || upper == "PRN" || upper == "AUX" || upper == "NUL" ||
        upper == "CONIN$" || upper == "CONOUT$" || upper == "CLOCK$") {
        return true;
    }
    if (!upper.starts_with("COM") && !upper.starts_with("LPT")) {
        return false;
    }
    const auto ordinal = std::string_view(upper).substr(3);
    return (ordinal.size() == 1 && ordinal.front() >= '0' && ordinal.front() <= '9') ||
           ordinal == "\xc2\xb9" || ordinal == "\xc2\xb2" || ordinal == "\xc2\xb3";
}

bool safe_component(std::string_view name)
{
    return !name.empty() && name.size() <= max_component_size && name.front() != '.' &&
           name.back() != '.' && name.back() != ' ' &&
           name.find_first_of("<>:\"/\\|?*") == std::string_view::npos &&
           std::ranges::none_of(name, [](char value) {
               const auto byte = static_cast<unsigned char>(value);
               return byte < 32 || byte == 127;
           }) && !reserved_device_name(name);
}

std::vector<fs::path> parent_components(std::string_view path, std::string_view name)
{
    if (!path.starts_with('/') || path.size() > 4096) {
        return {};
    }
    path.remove_prefix(1);
    std::vector<fs::path> parents;
    auto separator = path.find('/');
    while (separator != std::string_view::npos) {
        const auto component = path.substr(0, separator);
        if (!safe_component(component) || parents.size() == 128) {
            return {};
        }
        parents.push_back(native_path(component));
        path.remove_prefix(separator + 1);
        separator = path.find('/');
    }
    if (path != name) {
        return {};
    }
    return parents;
}

OutputDirectory make_run_root(const OutputDirectory& parent)
{
    const auto ticks = std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::system_clock::now().time_since_epoch()).count();
    const auto base = "recovery-" + std::to_string(ticks);
    for (unsigned attempt = 0; attempt < name_attempts; ++attempt) {
        const auto name = attempt == 0 ? base : base + "-" + std::to_string(attempt);
        if (auto created = parent.create_child(name)) {
            return std::move(*created);
        }
    }
    throw std::runtime_error("Could not reserve a unique recovery session directory");
}

fs::path collision_name(const fs::path& desired, std::uint64_t record, unsigned attempt)
{
    if (attempt == 0) {
        return desired;
    }
    auto suffixed = utf8_text(desired.stem()) + "-record-" + std::to_string(record);
    if (attempt > 1) {
        suffixed += "-" + std::to_string(attempt);
    }
    return native_path(suffixed + utf8_text(desired.extension()));
}

} // namespace

class SessionRecovery::Impl {
public:
    explicit Impl(const fs::path& destination)
        : owned_parent_(std::in_place, destination), root_(make_run_root(*owned_parent_)) {}
    explicit Impl(const OutputDirectory& destination) : root_(make_run_root(destination)) {}

    const fs::path& root() const noexcept { return root_.path(); }
    const OutputDirectory& directory() const noexcept { return root_; }

    SessionRecoveryResult recover(NtfsVolume& volume, const NtfsDeletedFile& file,
                                  const std::function<void()>& cancel,
                                  const std::function<void(std::uint64_t, std::uint64_t)>& progress)
    {
        SessionRecoveryResult result;
        result.record_id = file.record_id;
        if (cancel) {
            cancel();
        }
        if (file.status != NtfsRecoveryStatus::ready) {
            result.status = SessionRecoveryStatus::skipped;
            result.detail = file.detail;
            return result;
        }
        bool write_started = false;
        std::unique_ptr<ExclusiveOutput> output;
        try {
            std::vector<OutputDirectory> ancestry;
            const OutputDirectory* directory = &root_;
            fs::path relative_parent;
            const auto name_safe = safe_component(file.name);
            if (name_safe) {
                const auto components = parent_components(file.path, file.name);
                ancestry.reserve(components.size());
                for (const auto& component : components) {
                    if (cancel) {
                        cancel();
                    }
                    const auto child = relative_parent / component;
                    if (directories_.contains(child)) {
                        ancestry.push_back(directory->open_child(component));
                    } else if (auto created = directory->create_child(component)) {
                        ancestry.push_back(std::move(*created));
                        directories_.insert(child);
                    } else {
                        // A file or unmanaged directory blocks this hierarchy. Use the run root.
                        directory = &root_;
                        relative_parent.clear();
                        break;
                    }
                    directory = &ancestry.back();
                    relative_parent = child;
                }
            }

            const auto filename = name_safe
                ? native_path(file.name)
                : fs::path("record-" + std::to_string(file.record_id) + ".bin");
            for (unsigned attempt = 0; attempt < name_attempts; ++attempt) {
                const auto staging = ".recovery-" + std::to_string(file.record_id) + "-" +
                                     std::to_string(attempt) + ".partial";
                try {
                    output = std::make_unique<ExclusiveOutput>(*directory, staging);
                    break;
                } catch (const std::system_error& error) {
                    if (error.code() != std::errc::file_exists) {
                        throw;
                    }
                }
            }
            if (!output) {
                throw std::runtime_error("Could not reserve a unique recovery staging filename");
            }

            Sha256 hash;
            if (progress) {
                progress(0, file.size);
            }
            volume.read_file(file, [&](std::span<const std::byte> block) {
                if (cancel) {
                    cancel();
                }
                if (block.size() > file.size - result.bytes) {
                    throw std::runtime_error("Extracted data exceeds the selected file size");
                }
                write_started = true;
                output->write(block);
                hash.update(block);
                result.bytes += block.size();
                if (progress) {
                    progress(result.bytes, file.size);
                }
            });
            if (result.bytes != file.size) {
                throw std::runtime_error("Extracted length differs from the selected file size");
            }
            auto sha256 = hash.hex_digest();
            std::string detail = "Readback matches the extracted stream. Original file integrity is unknown.";
            output->verify(result.bytes, sha256, cancel);
            for (unsigned attempt = 0; attempt < name_attempts; ++attempt) {
                if (cancel) {
                    cancel();
                }
                const auto actual = collision_name(filename, file.record_id, attempt);
                auto relative_path = relative_parent / actual;
                try {
                    output->publish(actual);
                } catch (const std::system_error& error) {
                    if (error.code() == std::errc::file_exists) {
                        continue;
                    }
                    throw;
                }
                result.relative_path = std::move(relative_path);
                result.sha256 = std::move(sha256);
                result.detail = std::move(detail);
                result.status = SessionRecoveryStatus::extracted;
                return result;
            }
            throw std::runtime_error("Could not publish under a unique recovery filename");
        } catch (const std::runtime_error& error) {
            result.status = write_started ? SessionRecoveryStatus::partial : SessionRecoveryStatus::failed;
            result.detail = error.what();
            if (output) {
                result.detail += output->discard() ? ". The unfinished file was discarded."
                                                   : ". Could not confirm removal of the unfinished file.";
            }
        }
        return result;
    }

private:
    std::optional<OutputDirectory> owned_parent_;
    OutputDirectory root_;
    std::set<fs::path> directories_;
};

SessionRecovery::SessionRecovery(const fs::path& checked_destination)
    : impl_(std::make_unique<Impl>(checked_destination)) {}

SessionRecovery::SessionRecovery(const OutputDirectory& checked_destination)
    : impl_(std::make_unique<Impl>(checked_destination)) {}

SessionRecovery::~SessionRecovery() = default;

const fs::path& SessionRecovery::root() const noexcept { return impl_->root(); }

const OutputDirectory& SessionRecovery::directory() const noexcept { return impl_->directory(); }

SessionRecoveryResult SessionRecovery::recover(
    NtfsVolume& volume, const NtfsDeletedFile& file, const std::function<void()>& cancel,
    const std::function<void(std::uint64_t, std::uint64_t)>& progress)
{
    return impl_->recover(volume, file, cancel, progress);
}

} // namespace recovery
