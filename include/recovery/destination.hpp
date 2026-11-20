#pragma once

#include <cstddef>
#include <cstdint>
#include <filesystem>
#include <functional>
#include <memory>
#include <optional>
#include <span>
#include <string_view>

namespace recovery {

// Checks existing storage and returns the resolved destination directory.
[[nodiscard]] std::filesystem::path ensure_existing_distinct_storage(
    const std::filesystem::path& image, const std::filesystem::path& destination_directory);

[[nodiscard]] std::filesystem::path ensure_existing_distinct_storage(
    std::uint32_t disk_number, const std::filesystem::path& destination_directory);

// A directory held open for safe creation of immediate children.
class OutputDirectory final {
public:
    explicit OutputDirectory(const std::filesystem::path& verified_path);
    ~OutputDirectory();
    OutputDirectory(OutputDirectory&&) noexcept;
    OutputDirectory& operator=(OutputDirectory&&) noexcept;

    [[nodiscard]] const std::filesystem::path& path() const noexcept;
    [[nodiscard]] std::optional<OutputDirectory> create_child(const std::filesystem::path& name) const;
    [[nodiscard]] OutputDirectory open_child(const std::filesystem::path& name) const;

private:
    struct State;
    explicit OutputDirectory(std::unique_ptr<State> state);
    std::unique_ptr<State> state_;
    friend class ExclusiveOutput;
};

// Creates a new binary file exclusively. An unfinished file is removed when possible.
class ExclusiveOutput final {
public:
    explicit ExclusiveOutput(const std::filesystem::path& path);
    ExclusiveOutput(const OutputDirectory& directory, const std::filesystem::path& name);
    ~ExclusiveOutput();

    ExclusiveOutput(const ExclusiveOutput&) = delete;
    ExclusiveOutput& operator=(const ExclusiveOutput&) = delete;

    void write(std::span<const std::byte> data);
    void finish();
    [[nodiscard]] bool discard() noexcept;
    void verify(std::uint64_t size, std::string_view sha256,
                const std::function<void()>& cancel = {});
    // Publishes this verified staging file in the same directory without replacing an entry.
    void publish(const std::filesystem::path& name);

private:
    struct State;
    void flush();
    std::unique_ptr<State> state_;
};

} // namespace recovery
