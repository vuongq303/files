#include "recovery/destination.hpp"
#include "recovery/sha256.hpp"

#include <algorithm>
#include <cstring>
#include <limits>
#include <new>
#include <set>
#include <stdexcept>
#include <string>
#include <system_error>
#include <vector>

#ifdef _WIN32
#include "windows_storage.hpp"
#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <windows.h>
#include <winioctl.h>
#else
#include <cerrno>
#include <fcntl.h>
#include <sys/stat.h>
#include <unistd.h>
#ifdef __linux__
#include <linux/fs.h>
#include <linux/magic.h>
#include <sys/syscall.h>
#include <sys/sysmacros.h>
#include <sys/vfs.h>
#endif
#endif

namespace recovery {
namespace {

namespace fs = std::filesystem;

void require_filename(const fs::path& name)
{
    if (name.empty() || name == "." || name == "..") {
        throw std::invalid_argument("Output path must end in a filename");
    }
    const auto& value = name.native();
    using character = fs::path::value_type;
    if (value.find(character{}) != fs::path::string_type::npos) {
        throw std::invalid_argument("Output filename contains a NUL character");
    }
#ifdef _WIN32
    if (value.find_first_of(L"<>:\"/\\|?*") != std::wstring::npos ||
        value.back() == L'.' || value.back() == L' ') {
        throw std::invalid_argument("Output filename contains unsupported Windows characters");
    }
#endif
}

void require_component(const fs::path& name)
{
    require_filename(name);
    if (name != name.filename() || name.has_root_path()) {
        throw std::invalid_argument("Output path component must be a single filename");
    }
}

#ifdef _WIN32

struct CloseHandle {
    void operator()(void* handle) const noexcept { ::CloseHandle(handle); }
};
using Handle = std::unique_ptr<void, CloseHandle>;

[[noreturn]] void win_error(DWORD error, const char* operation)
{
    throw std::system_error(static_cast<int>(error), std::system_category(), operation);
}

constexpr DWORD metadata_share = FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE;

Handle open_metadata(const fs::path& path, DWORD access, DWORD flags, const char* operation)
{
    const auto handle = ::CreateFileW(path.c_str(), access, metadata_share, nullptr, OPEN_EXISTING,
                                       flags, nullptr);
    if (handle == INVALID_HANDLE_VALUE) {
        win_error(::GetLastError(), operation);
    }
    return Handle(handle);
}

std::wstring final_guid_path(HANDLE handle, bool expect_directory, bool refuse_reparse)
{
    BY_HANDLE_FILE_INFORMATION info{};
    if (!::GetFileInformationByHandle(handle, &info)) {
        win_error(::GetLastError(), "Read source or destination attributes");
    }
    if (refuse_reparse && (info.dwFileAttributes & FILE_ATTRIBUTE_REPARSE_POINT) != 0) {
        throw std::runtime_error("Recovery directory is a reparse point");
    }
    if (::GetFileType(handle) != FILE_TYPE_DISK ||
        ((info.dwFileAttributes & FILE_ATTRIBUTE_DIRECTORY) != 0) != expect_directory) {
        throw std::invalid_argument(expect_directory ? "Destination must be an existing directory"
                                                     : "Source image must be an existing regular file");
    }

    constexpr DWORD flags = VOLUME_NAME_GUID | FILE_NAME_NORMALIZED;
    const DWORD needed = ::GetFinalPathNameByHandleW(handle, nullptr, 0, flags);
    if (needed == 0) {
        win_error(::GetLastError(), "Resolve local volume GUID path");
    }
    std::wstring result(needed, L'\0');
    const DWORD length = ::GetFinalPathNameByHandleW(handle, result.data(), needed, flags);
    if (length == 0) {
        win_error(::GetLastError(), "Resolve local volume GUID path");
    }
    if (length >= result.size() || !result.starts_with(L"\\\\?\\Volume{")) {
        throw std::runtime_error("Could not verify a local Windows volume");
    }
    result.resize(length);
    return result;
}

std::wstring final_guid_path(const fs::path& path, bool expect_directory)
{
    const auto handle = open_metadata(path, FILE_READ_ATTRIBUTES, FILE_FLAG_BACKUP_SEMANTICS,
                                      "Open source or destination for storage verification");
    return final_guid_path(handle.get(), expect_directory, false);
}

Handle lock_directory(const fs::path& path)
{
    const auto handle = ::CreateFileW(path.c_str(), FILE_READ_ATTRIBUTES,
                                       FILE_SHARE_READ | FILE_SHARE_WRITE, nullptr, OPEN_EXISTING,
                                       FILE_FLAG_BACKUP_SEMANTICS | FILE_FLAG_OPEN_REPARSE_POINT, nullptr);
    if (handle == INVALID_HANDLE_VALUE) {
        win_error(::GetLastError(), "Open recovery directory without following reparse points");
    }
    return Handle(handle);
}

bool same_windows_path(const fs::path& first, const fs::path& second)
{
    return ::CompareStringOrdinal(first.c_str(), -1, second.c_str(), -1, TRUE) == CSTR_EQUAL;
}

bool existing_windows_entry(const fs::path& path, DWORD error)
{
    return error == ERROR_FILE_EXISTS || error == ERROR_ALREADY_EXISTS ||
           (error == ERROR_ACCESS_DENIED && ::GetFileAttributesW(path.c_str()) != INVALID_FILE_ATTRIBUTES);
}

std::set<std::uint32_t> volume_disks(const std::wstring& final_path)
{
    const auto end = final_path.find(L"}\\", 11);
    if (end == std::wstring::npos) {
        throw std::runtime_error("Could not identify a local volume from its GUID path");
    }

    const auto volume = open_metadata(fs::path(final_path.substr(0, end + 1)), 0,
                                      FILE_ATTRIBUTE_NORMAL, "Open volume for disk extent verification");
    constexpr std::size_t extent_offset = offsetof(VOLUME_DISK_EXTENTS, Extents);
    constexpr std::size_t max_extents = 1024;
    std::vector<std::byte> buffer(extent_offset + sizeof(DISK_EXTENT) * max_extents);
    DWORD received = 0;
    if (!::DeviceIoControl(volume.get(), IOCTL_VOLUME_GET_VOLUME_DISK_EXTENTS, nullptr, 0,
                           buffer.data(), static_cast<DWORD>(buffer.size()), &received, nullptr)) {
        win_error(::GetLastError(), "Read volume disk extents for storage verification");
    }

    DWORD count = 0;
    if (received < extent_offset) {
        throw std::runtime_error("Short volume disk extent response");
    }
    std::memcpy(&count, buffer.data(), sizeof(count));
    if (count == 0 || count > max_extents || count > (received - extent_offset) / sizeof(DISK_EXTENT)) {
        throw std::runtime_error("Missing or invalid volume disk extents");
    }

    std::set<std::uint32_t> result;
    for (std::size_t index = 0; index < count; ++index) {
        DISK_EXTENT extent{};
        std::memcpy(&extent, buffer.data() + extent_offset + index * sizeof(extent), sizeof(extent));
        if (extent.DiskNumber == std::numeric_limits<DWORD>::max() ||
            extent.ExtentLength.QuadPart <= 0 || extent.StartingOffset.QuadPart < 0) {
            throw std::runtime_error("Volume returned an invalid disk extent");
        }
        result.insert(extent.DiskNumber);
    }
    return result;
}

void require_direct_disk_numbers(const std::set<std::uint32_t>& disks)
{
    for (const auto number : disks) {
        const auto path = fs::path(L"\\\\.\\PhysicalDrive" + std::to_wstring(number));
        const auto disk = open_metadata(path, 0, FILE_ATTRIBUTE_NORMAL,
                                        "Open backing disk for storage verification");
        STORAGE_PROPERTY_QUERY query{};
        query.PropertyId = StorageDeviceProperty;
        query.QueryType = PropertyStandardQuery;

        // Only the fixed descriptor prefix is used. The full buffer accommodates
        // the variable-length device strings, which many drivers return with it.
        std::vector<std::byte> buffer(4096);
        DWORD received = 0;
        if (!::DeviceIoControl(disk.get(), IOCTL_STORAGE_QUERY_PROPERTY, &query,
                               static_cast<DWORD>(sizeof(query)), buffer.data(),
                               static_cast<DWORD>(buffer.size()), &received, nullptr)) {
            win_error(::GetLastError(), "Read backing disk type for storage verification");
        }
        constexpr auto bus_end = offsetof(STORAGE_DEVICE_DESCRIPTOR, BusType) +
                                 sizeof(STORAGE_BUS_TYPE);
        if (received < bus_end) {
            throw std::runtime_error("Short storage device descriptor during backing disk verification");
        }
        STORAGE_BUS_TYPE bus{};
        std::memcpy(&bus, buffer.data() + offsetof(STORAGE_DEVICE_DESCRIPTOR, BusType), sizeof(bus));
        switch (bus) {
        case BusTypeScsi:
        case BusTypeAtapi:
        case BusTypeAta:
        case BusTypeUsb:
        case BusTypeSas:
        case BusTypeSata:
        case BusTypeSd:
        case BusTypeMmc:
        case BusTypeNvme:
            break;
        default:
            throw std::runtime_error("Could not verify backing media for a virtual, remote or unknown disk");
        }
    }
}

#else

[[noreturn]] void posix_error(int error, const char* operation)
{
    throw std::system_error(error, std::generic_category(), operation);
}

struct stat metadata(const fs::path& path, bool expect_directory)
{
    struct stat result{};
    if (::stat(path.c_str(), &result) != 0) {
        posix_error(errno, "Read source or destination attributes");
    }
    if (expect_directory ? !S_ISDIR(result.st_mode) : !S_ISREG(result.st_mode)) {
        throw std::invalid_argument(expect_directory ? "Destination must be an existing directory"
                                                     : "Source image must be an existing regular file");
    }
    return result;
}

#ifdef __linux__

long filesystem_type(const fs::path& path)
{
    struct statfs result{};
    if (::statfs(path.c_str(), &result) != 0) {
        posix_error(errno, "Read source or destination filesystem type");
    }
    return result.f_type;
}

bool network_or_fuse(long type)
{
    return type == NFS_SUPER_MAGIC || type == CIFS_SUPER_MAGIC || type == SMB2_SUPER_MAGIC ||
           type == CEPH_SUPER_MAGIC || type == CODA_SUPER_MAGIC || type == AFS_SUPER_MAGIC ||
           type == NCP_SUPER_MAGIC || type == FUSE_SUPER_MAGIC || type == V9FS_MAGIC;
}

bool linux_backing_disks(const fs::path& device, std::set<fs::path>& found,
                         std::set<fs::path>& visited)
{
    if (!visited.insert(device).second) {
        return true;
    }
    if (fs::exists(device / "partition")) {
        return linux_backing_disks(device.parent_path(), found, visited);
    }

    // Loop devices carry filesystem data on some other backing filesystem.
    // Reject them unless the destination is a distinct in-memory filesystem.
    if (fs::exists(device / "loop") || !fs::is_directory(device / "slaves")) {
        return false;
    }

    bool has_lower = false;
    for (const auto& slave : fs::directory_iterator(device / "slaves")) {
        has_lower = true;
        if (!linux_backing_disks(fs::canonical(slave.path()), found, visited)) {
            return false;
        }
    }
    if (!has_lower) {
        const auto device_path = device.string();
        if (device_path.starts_with("/sys/devices/virtual/")) {
            return false;
        }
        found.insert(device);
    }
    return true;
}

std::set<fs::path> backing_disks(dev_t device_id)
{
    const auto sys_device = fs::path("/sys/dev/block") /
                            (std::to_string(major(device_id)) + ":" + std::to_string(minor(device_id)));
    std::error_code error;
    const auto device = fs::canonical(sys_device, error);
    std::set<fs::path> found;
    std::set<fs::path> visited;
    if (error || !linux_backing_disks(device, found, visited) || found.empty()) {
        throw std::runtime_error("Could not verify backing disks from Linux device metadata");
    }
    return found;
}

void verify_linux_storage(const fs::path& image, const fs::path& destination,
                          const struct stat& source, const struct stat& target)
{
    const auto image_type = filesystem_type(image);
    const auto target_type = filesystem_type(destination);
    if (network_or_fuse(image_type) || network_or_fuse(target_type)) {
        throw std::runtime_error("Could not verify backing media for a network or FUSE filesystem");
    }
    if (target_type == TMPFS_MAGIC || target_type == RAMFS_MAGIC ||
        image_type == TMPFS_MAGIC || image_type == RAMFS_MAGIC) {
        return;
    }

    const auto source_disks = backing_disks(source.st_dev);
    const auto target_disks = backing_disks(target.st_dev);
    for (const auto& disk : target_disks) {
        if (source_disks.contains(disk)) {
            throw std::invalid_argument("Source image and destination share a backing disk");
        }
    }
}
#endif // __linux__
#endif // _WIN32

} // namespace

#ifdef _WIN32
std::wstring windows_storage::directory_guid_path(const fs::path& directory)
{
    return final_guid_path(directory, true);
}
#endif

fs::path ensure_existing_distinct_storage(const fs::path& image,
                                          const fs::path& destination_directory)
{
#ifdef _WIN32
    const auto source_path = final_guid_path(image, false);
    const auto target_path = final_guid_path(destination_directory, true);
    const auto source_disks = volume_disks(source_path);
    const auto target_disks = volume_disks(target_path);
    for (const auto number : target_disks) {
        if (source_disks.contains(number)) {
            throw std::invalid_argument("Source image and destination share a backing disk");
        }
    }
    require_direct_disk_numbers(source_disks);
    require_direct_disk_numbers(target_disks);
    return fs::path(target_path);
#else
    const auto target_path = fs::canonical(destination_directory);
    const auto source = metadata(image, false);
    const auto target = metadata(target_path, true);
    if (source.st_dev == target.st_dev) {
        throw std::invalid_argument("Source image and destination are on the same filesystem");
    }
#ifdef __linux__
    verify_linux_storage(image, target_path, source, target);
#endif
    return target_path;
#endif
}

fs::path ensure_existing_distinct_storage(std::uint32_t disk_number,
                                          const fs::path& destination_directory)
{
#ifdef _WIN32
    const auto target_path = final_guid_path(destination_directory, true);
    const auto target_disks = volume_disks(target_path);
    if (target_disks.contains(disk_number)) {
        throw std::invalid_argument("Destination shares the source disk");
    }
    require_direct_disk_numbers({disk_number});
    require_direct_disk_numbers(target_disks);
    return fs::path(target_path);
#else
    static_cast<void>(disk_number);
    static_cast<void>(destination_directory);
    throw std::runtime_error("Physical disk destination verification requires Windows");
#endif
}

struct OutputDirectory::State {
    fs::path path;
#ifdef _WIN32
    Handle handle;
#else
    int fd = -1;
    dev_t device{};

    ~State()
    {
        if (fd >= 0) {
            ::close(fd);
        }
    }

    void read_device()
    {
        struct stat info{};
        if (::fstat(fd, &info) != 0) {
            posix_error(errno, "Read recovery directory identity");
        }
        device = info.st_dev;
    }
#endif
};

OutputDirectory::OutputDirectory(const fs::path& verified_path) : state_(std::make_unique<State>())
{
#ifdef _WIN32
    state_->handle = lock_directory(verified_path);
    state_->path = fs::path(final_guid_path(state_->handle.get(), true, true));
    if (verified_path.native().starts_with(L"\\\\?\\Volume{") &&
        !same_windows_path(verified_path, state_->path)) {
        throw std::runtime_error("Recovery directory changed after storage verification");
    }
#else
    state_->path = fs::absolute(verified_path);
    state_->fd = ::open(state_->path.c_str(), O_RDONLY | O_DIRECTORY | O_CLOEXEC | O_NOFOLLOW);
    if (state_->fd < 0) {
        posix_error(errno, "Open recovery directory without following links");
    }
    state_->read_device();
#endif
}

OutputDirectory::OutputDirectory(std::unique_ptr<State> state) : state_(std::move(state)) {}
OutputDirectory::~OutputDirectory() = default;
OutputDirectory::OutputDirectory(OutputDirectory&&) noexcept = default;
OutputDirectory& OutputDirectory::operator=(OutputDirectory&&) noexcept = default;

const fs::path& OutputDirectory::path() const noexcept { return state_->path; }

OutputDirectory OutputDirectory::open_child(const fs::path& name) const
{
    require_component(name);
    auto child = std::make_unique<State>();
    child->path = state_->path / name;
#ifdef _WIN32
    child->handle = lock_directory(child->path);
    const fs::path resolved(final_guid_path(child->handle.get(), true, true));
    if (!same_windows_path(child->path, resolved)) {
        throw std::runtime_error("Recovery directory escapes its parent");
    }
#else
    child->fd = ::openat(state_->fd, name.c_str(), O_RDONLY | O_DIRECTORY | O_CLOEXEC | O_NOFOLLOW);
    if (child->fd < 0) {
        posix_error(errno, "Open recovery subdirectory without following links");
    }
    child->read_device();
    if (child->device != state_->device) {
        throw std::runtime_error("Recovery subdirectory crosses a filesystem boundary");
    }
#endif
    return OutputDirectory(std::move(child));
}

std::optional<OutputDirectory> OutputDirectory::create_child(const fs::path& name) const
{
    require_component(name);
#ifdef _WIN32
    if (!::CreateDirectoryW((state_->path / name).c_str(), nullptr)) {
        const auto error = ::GetLastError();
        if (error == ERROR_ALREADY_EXISTS || error == ERROR_FILE_EXISTS) {
            return std::nullopt;
        }
        win_error(error, "Create recovery subdirectory");
    }
#else
    if (::mkdirat(state_->fd, name.c_str(), S_IRWXU) != 0) {
        const auto error = errno;
        if (error == EEXIST) {
            return std::nullopt;
        }
        posix_error(error, "Create recovery subdirectory");
    }
#endif
    return open_child(name);
}

struct ExclusiveOutput::State {
    bool verified = false;
#ifdef _WIN32
    HANDLE file = INVALID_HANDLE_VALUE;
    fs::path directory;

    bool discard() noexcept
    {
        if (file == INVALID_HANDLE_VALUE) {
            return false;
        }
        FILE_DISPOSITION_INFO disposition{};
        disposition.DeleteFile = TRUE;
        const bool marked = ::SetFileInformationByHandle(file, FileDispositionInfo, &disposition,
                                                         sizeof(disposition)) != 0;
        if (!marked || !::CloseHandle(file)) {
            return false;
        }
        file = INVALID_HANDLE_VALUE;
        return true;
    }

    ~State()
    {
        if (file != INVALID_HANDLE_VALUE && !discard()) {
            ::CloseHandle(file);
        }
    }
#else
    int directory = -1;
    int file = -1;
    fs::path filename;
    dev_t device{};
    ino_t inode{};
    bool identified = false;
    bool finished = false;

    bool discard() noexcept
    {
        if (identified && !finished) {
            struct stat current{};
            if (::fstatat(directory, filename.c_str(), &current, AT_SYMLINK_NOFOLLOW) == 0 &&
                current.st_dev == device && current.st_ino == inode &&
                ::unlinkat(directory, filename.c_str(), 0) == 0) {
                identified = false;
                return true;
            }
        }
        return false;
    }

    ~State()
    {
        discard();
        if (file >= 0) {
            ::close(file);
        }
        if (directory >= 0) {
            ::close(directory);
        }
    }
#endif
};

ExclusiveOutput::ExclusiveOutput(const fs::path& path)
    : ExclusiveOutput(OutputDirectory{
#ifdef _WIN32
          fs::path(final_guid_path(path.has_parent_path() ? path.parent_path() : fs::path("."), true))
#else
          fs::canonical(path.has_parent_path() ? path.parent_path() : fs::path("."))
#endif
      }, path.filename())
{}

ExclusiveOutput::ExclusiveOutput(const OutputDirectory& directory, const fs::path& name)
    : state_(std::make_unique<State>())
{
    require_component(name);
#ifdef _WIN32
    state_->directory = directory.path();
    const auto output_path = state_->directory / name;
    state_->file = ::CreateFileW(output_path.c_str(), GENERIC_READ | GENERIC_WRITE | DELETE, FILE_SHARE_READ,
                                  nullptr, CREATE_NEW, FILE_ATTRIBUTE_NORMAL, nullptr);
    if (state_->file == INVALID_HANDLE_VALUE) {
        const auto error = ::GetLastError();
        if (existing_windows_entry(output_path, error)) {
            throw std::system_error(std::make_error_code(std::errc::file_exists), "Create exclusive output");
        }
        win_error(error, "Create exclusive output in recovery directory");
    }
#else
    state_->filename = name;
    state_->directory = ::fcntl(directory.state_->fd, F_DUPFD_CLOEXEC, 0);
    if (state_->directory < 0) {
        posix_error(errno, "Duplicate recovery directory handle");
    }
    state_->file = ::openat(state_->directory, name.c_str(),
                            O_RDWR | O_CREAT | O_EXCL | O_CLOEXEC | O_NOFOLLOW, S_IRUSR | S_IWUSR);
    if (state_->file < 0) {
        posix_error(errno, "Create exclusive output in recovery directory");
    }
    struct stat info{};
    if (::fstat(state_->file, &info) != 0) {
        posix_error(errno, "Read new output identity");
    }
    state_->device = info.st_dev;
    state_->inode = info.st_ino;
    state_->identified = true;
#endif
}

ExclusiveOutput::~ExclusiveOutput() = default;

bool ExclusiveOutput::discard() noexcept
{
    state_->verified = false;
    return state_->discard();
}

void ExclusiveOutput::write(std::span<const std::byte> data)
{
#ifdef _WIN32
    if (state_->file == INVALID_HANDLE_VALUE) {
#else
    if (state_->file < 0) {
#endif
        throw std::logic_error("Output file is already closed");
    }
    state_->verified = false;

    constexpr std::size_t write_chunk = 1024 * 1024;
    while (!data.empty()) {
        const auto length = std::min(data.size(), write_chunk);
#ifdef _WIN32
        DWORD written = 0;
        if (!::WriteFile(state_->file, data.data(), static_cast<DWORD>(length), &written, nullptr)) {
            win_error(::GetLastError(), "Write output file");
        }
#else
        const auto written = ::write(state_->file, data.data(), length);
        if (written < 0) {
            if (errno == EINTR) {
                continue;
            }
            posix_error(errno, "Write output file");
        }
#endif
        if (written == 0) {
            throw std::runtime_error("Output write made no progress");
        }
        data = data.subspan(static_cast<std::size_t>(written));
    }
}

void ExclusiveOutput::flush()
{
#ifdef _WIN32
    if (state_->file == INVALID_HANDLE_VALUE) {
        throw std::logic_error("Output file is already closed");
    }
    if (!::FlushFileBuffers(state_->file)) {
        win_error(::GetLastError(), "Flush output file");
    }
#else
    if (state_->file < 0) {
        throw std::logic_error("Output file is already closed");
    }
    while (::fsync(state_->file) != 0) {
        if (errno != EINTR) {
            posix_error(errno, "Flush output file");
        }
    }
#endif
}

void ExclusiveOutput::finish()
{
    flush();
    state_->verified = false;
#ifdef _WIN32
    if (!::CloseHandle(state_->file)) {
        win_error(::GetLastError(), "Close output file");
    }
    state_->file = INVALID_HANDLE_VALUE;
#else
    const auto file = state_->file;
    state_->file = -1;
    if (::close(file) != 0) {
        posix_error(errno, "Close output file");
    }
    state_->finished = true;
#endif
}

void ExclusiveOutput::verify(std::uint64_t size, std::string_view digest,
                             const std::function<void()>& cancel)
{
    state_->verified = false;
    flush();
#ifdef _WIN32
    LARGE_INTEGER length{};
    if (!::GetFileSizeEx(state_->file, &length)) {
        win_error(::GetLastError(), "Get output size for verification");
    }
    const auto actual = length.QuadPart;
    const LARGE_INTEGER start{};
    if (!::SetFilePointerEx(state_->file, start, nullptr, FILE_BEGIN)) {
        win_error(::GetLastError(), "Seek output for readback");
    }
#else
    struct stat info{};
    if (::fstat(state_->file, &info) != 0) {
        posix_error(errno, "Get output size for verification");
    }
    const auto actual = info.st_size;
#endif
    if (actual < 0 || static_cast<std::uint64_t>(actual) != size) {
        throw std::runtime_error("Readback size differs from extracted stream");
    }

    Sha256 hash;
    std::vector<std::byte> buffer(static_cast<std::size_t>(std::min<std::uint64_t>(size, 1024 * 1024)));
    for (std::uint64_t offset = 0; offset < size;) {
        if (cancel) {
            cancel();
        }
        const auto requested = static_cast<std::size_t>(std::min<std::uint64_t>(size - offset, buffer.size()));
#ifdef _WIN32
        DWORD received = 0;
        if (!::ReadFile(state_->file, buffer.data(), static_cast<DWORD>(requested), &received, nullptr)) {
            win_error(::GetLastError(), "Read output for verification");
        }
#else
        const auto received = ::pread(state_->file, buffer.data(), requested, static_cast<off_t>(offset));
        if (received < 0) {
            if (errno == EINTR) {
                continue;
            }
            posix_error(errno, "Read output for verification");
        }
#endif
        if (received == 0) {
            throw std::runtime_error("Unexpected EOF during output readback");
        }
        const auto count = static_cast<std::size_t>(received);
        hash.update(std::span(buffer).first(count));
        offset += count;
    }
    if (hash.hex_digest() != digest) {
        throw std::runtime_error("SHA-256 readback differs from extracted stream");
    }
    if (cancel) {
        cancel();
    }
    state_->verified = true;
}

void ExclusiveOutput::publish(const fs::path& name)
{
    require_component(name);
    if (!state_->verified) {
        throw std::logic_error("Output must pass readback verification before publication");
    }
#ifdef _WIN32
    const auto target = state_->directory / name;
    const auto& filename = target.native();
    constexpr auto name_offset = offsetof(FILE_RENAME_INFO, FileName);
    const auto bytes = filename.size() * sizeof(wchar_t);
    if (bytes > std::numeric_limits<DWORD>::max() - name_offset - sizeof(wchar_t)) {
        throw std::runtime_error("Recovery filename exceeds Windows rename limits");
    }
    const auto info_size = std::max(sizeof(FILE_RENAME_INFO), name_offset + bytes + sizeof(wchar_t));
    std::vector<std::byte> storage(info_size);
    auto* info = ::new (storage.data()) FILE_RENAME_INFO{};
    info->FileNameLength = static_cast<DWORD>(bytes);
    std::memcpy(storage.data() + name_offset, filename.data(), bytes);
    if (!::SetFileInformationByHandle(state_->file, FileRenameInfo, info, static_cast<DWORD>(info_size))) {
        const auto error = ::GetLastError();
        if (existing_windows_entry(target, error)) {
            throw std::system_error(std::make_error_code(std::errc::file_exists), "Publish recovery output");
        }
        win_error(error, "Publish recovery output without replacement");
    }
#else
    auto final_name = name;
    struct stat staged{};
    if (::fstatat(state_->directory, state_->filename.c_str(), &staged, AT_SYMLINK_NOFOLLOW) != 0) {
        posix_error(errno, "Check recovery staging file identity");
    }
    if (staged.st_dev != state_->device || staged.st_ino != state_->inode) {
        throw std::runtime_error("Recovery staging file was replaced before publication");
    }
    bool renamed = false;
#if defined(__linux__) && defined(SYS_renameat2)
    if (::syscall(SYS_renameat2, state_->directory, state_->filename.c_str(), state_->directory,
                  final_name.c_str(), RENAME_NOREPLACE) == 0) {
        renamed = true;
    } else if (errno != ENOSYS && errno != EINVAL && errno != EOPNOTSUPP) {
        posix_error(errno, "Publish recovery output without replacement");
    }
#endif
    if (!renamed) {
        if (::linkat(state_->directory, state_->filename.c_str(), state_->directory, final_name.c_str(), 0) != 0) {
            posix_error(errno, "Publish recovery output without replacement");
        }
        if (::unlinkat(state_->directory, state_->filename.c_str(), 0) != 0) {
            const auto error = errno;
            struct stat linked{};
            if (::fstatat(state_->directory, final_name.c_str(), &linked, AT_SYMLINK_NOFOLLOW) == 0 &&
                linked.st_dev == state_->device && linked.st_ino == state_->inode) {
                ::unlinkat(state_->directory, final_name.c_str(), 0);
            }
            posix_error(error, "Remove staging name after recovery publication");
        }
    }
    state_->filename = std::move(final_name);
#endif
    finish();
}

} // namespace recovery
