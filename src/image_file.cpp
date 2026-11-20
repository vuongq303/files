#include "recovery/image_file.hpp"

#include <algorithm>
#include <limits>
#include <stdexcept>
#include <string>
#include <system_error>

#ifdef _WIN32
#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <windows.h>
#else
#include <cerrno>
#include <fcntl.h>
#include <sys/file.h>
#include <sys/stat.h>
#include <unistd.h>
#endif

namespace recovery {
namespace {

namespace fs = std::filesystem;

constexpr std::size_t block_size = 1024 * 1024;

void validate_filename(const fs::path& filename)
{
    const auto& text = filename.native();
    if (filename.empty() || filename == "." || filename == ".." ||
        text.find(fs::path::value_type{}) != fs::path::string_type::npos) {
        throw std::invalid_argument("Image or checkpoint path must end in a filename");
    }
#ifdef _WIN32
    if (text.find_first_of(L"<>:\"/\\|?*") != std::wstring::npos ||
        text.back() == L'.' || text.back() == L' ') {
        throw std::invalid_argument("Image or checkpoint filename uses unsupported Windows characters");
    }
#endif
}

#ifdef _WIN32

using NativeOffset = LONGLONG;

struct CloseFile {
    void operator()(void* handle) const noexcept { ::CloseHandle(handle); }
};
using FileHandle = std::unique_ptr<void, CloseFile>;

[[noreturn]] void win_error(DWORD code, const char* operation)
{
    throw std::system_error(static_cast<int>(code), std::system_category(), operation);
}

fs::path local_parent(const fs::path& path)
{
    const auto handle = ::CreateFileW(path.c_str(), FILE_READ_ATTRIBUTES,
                                      FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE,
                                      nullptr, OPEN_EXISTING, FILE_FLAG_BACKUP_SEMANTICS, nullptr);
    if (handle == INVALID_HANDLE_VALUE) {
        win_error(::GetLastError(), "Open image or checkpoint directory");
    }
    const FileHandle directory(handle);
    BY_HANDLE_FILE_INFORMATION info{};
    if (!::GetFileInformationByHandle(directory.get(), &info)) {
        win_error(::GetLastError(), "Read image or checkpoint directory attributes");
    }
    if (::GetFileType(directory.get()) != FILE_TYPE_DISK ||
        (info.dwFileAttributes & FILE_ATTRIBUTE_DIRECTORY) == 0) {
        throw std::invalid_argument("Image or checkpoint parent must be an existing directory");
    }

    constexpr DWORD flags = VOLUME_NAME_GUID | FILE_NAME_NORMALIZED;
    const auto needed = ::GetFinalPathNameByHandleW(directory.get(), nullptr, 0, flags);
    if (needed == 0) {
        win_error(::GetLastError(), "Resolve local image or checkpoint directory");
    }
    std::wstring resolved(needed, L'\0');
    const auto length = ::GetFinalPathNameByHandleW(directory.get(), resolved.data(), needed, flags);
    if (length == 0) {
        win_error(::GetLastError(), "Resolve local image or checkpoint directory");
    }
    if (length >= resolved.size() || !resolved.starts_with(L"\\\\?\\Volume{")) {
        throw std::runtime_error("Image and checkpoint files require a local Windows volume");
    }
    resolved.resize(length);
    return fs::path(resolved);
}

void seek(HANDLE file, std::uint64_t offset)
{
    LARGE_INTEGER position{};
    position.QuadPart = static_cast<NativeOffset>(offset);
    if (!::SetFilePointerEx(file, position, nullptr, FILE_BEGIN)) {
        win_error(::GetLastError(), "Seek image or checkpoint file");
    }
}

#else

using NativeOffset = off_t;
static_assert(sizeof(NativeOffset) >= 8);

[[noreturn]] void posix_error(int code, const char* operation)
{
    throw std::system_error(code, std::generic_category(), operation);
}

void require_regular_single_link(const struct stat& info)
{
    if (!S_ISREG(info.st_mode) || info.st_nlink != 1) {
        throw std::invalid_argument("Image or checkpoint must be a regular single-link file");
    }
}

#endif

void validate_extent(std::uint64_t offset, std::uint64_t length)
{
    constexpr auto max_offset = static_cast<std::uint64_t>(std::numeric_limits<NativeOffset>::max());
    if (offset > max_offset || length > max_offset - offset) {
        throw std::out_of_range("Image or checkpoint I/O extends beyond the platform file offset limit");
    }
}

[[noreturn]] void throw_short_read(std::uint64_t offset)
{
    throw std::runtime_error("Short read in image or checkpoint at byte " + std::to_string(offset));
}

} // namespace

struct ImageFile::State {
#ifdef _WIN32
    FileHandle file;
#else
    int directory = -1;
    int file = -1;
    fs::path filename;
    dev_t device{};
    ino_t inode{};
    bool directory_flushed = false;

    ~State()
    {
        if (file >= 0) {
            ::close(file);
        }
        if (directory >= 0) {
            ::close(directory);
        }
    }
#endif
    bool created = false;

    auto handle() const
    {
#ifdef _WIN32
        if (file) {
            return file.get();
        }
#else
        if (file >= 0) {
            return file;
        }
#endif
        throw std::logic_error("Image or checkpoint file has already been closed");
    }
};

ImageFile::ImageFile(const fs::path& path, bool resume) : state_(std::make_unique<State>())
{
    const auto filename = path.filename();
    validate_filename(filename);
    const auto parent = path.has_parent_path() ? path.parent_path() : fs::path(".");
#ifdef _WIN32
    const auto file_path = local_parent(parent) / filename;
    constexpr DWORD disallowed = FILE_ATTRIBUTE_DIRECTORY | FILE_ATTRIBUTE_REPARSE_POINT |
                                 FILE_ATTRIBUTE_DEVICE;
    if (resume) {
        const auto attributes = ::GetFileAttributesW(file_path.c_str());
        if (attributes == INVALID_FILE_ATTRIBUTES) {
            win_error(::GetLastError(), "Check existing image or checkpoint attributes");
        }
        if ((attributes & disallowed) != 0) {
            throw std::invalid_argument("Image or checkpoint must be a regular non-reparse file");
        }
    }

    const DWORD access = GENERIC_READ | GENERIC_WRITE | (resume ? 0 : DELETE);
    const auto handle = ::CreateFileW(file_path.c_str(), access, 0, nullptr,
                                     resume ? OPEN_EXISTING : CREATE_NEW,
                                     FILE_ATTRIBUTE_NORMAL | FILE_FLAG_OPEN_REPARSE_POINT, nullptr);
    if (handle == INVALID_HANDLE_VALUE) {
        win_error(::GetLastError(), resume ? "Lock existing image or checkpoint"
                                          : "Create exclusive image or checkpoint");
    }
    state_->file.reset(handle);
    state_->created = !resume;

    BY_HANDLE_FILE_INFORMATION info{};
    if (!::GetFileInformationByHandle(handle, &info)) {
        const DWORD error = ::GetLastError();
        discard_new();
        win_error(error, "Read image or checkpoint file identity");
    }
    if (::GetFileType(handle) != FILE_TYPE_DISK || (info.dwFileAttributes & disallowed) != 0 ||
        info.nNumberOfLinks != 1) {
        discard_new();
        throw std::invalid_argument("Image or checkpoint must be a regular single-link, non-reparse file");
    }
#else
    state_->filename = filename;
    const auto directory_path = fs::canonical(parent);
    state_->directory = ::open(directory_path.c_str(), O_RDONLY | O_DIRECTORY | O_CLOEXEC | O_NOFOLLOW);
    if (state_->directory < 0) {
        posix_error(errno, "Open image or checkpoint directory");
    }

    struct stat before{};
    if (resume) {
        if (::fstatat(state_->directory, filename.c_str(), &before, AT_SYMLINK_NOFOLLOW) != 0) {
            posix_error(errno, "Check existing image or checkpoint attributes");
        }
        require_regular_single_link(before);
    }
    const int flags = O_RDWR | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK | (resume ? 0 : O_CREAT | O_EXCL);
    state_->file = ::openat(state_->directory, filename.c_str(), flags, S_IRUSR | S_IWUSR);
    if (state_->file < 0) {
        posix_error(errno, resume ? "Open existing image or checkpoint" : "Create exclusive image or checkpoint");
    }
    while (::flock(state_->file, LOCK_EX | LOCK_NB) != 0) {
        if (errno != EINTR) {
            posix_error(errno, "Lock image or checkpoint file");
        }
    }

    struct stat info{};
    if (::fstat(state_->file, &info) != 0) {
        posix_error(errno, "Read image or checkpoint file identity");
    }
    require_regular_single_link(info);
    if (resume && (before.st_dev != info.st_dev || before.st_ino != info.st_ino)) {
        throw std::runtime_error("Image or checkpoint was replaced while opening");
    }
    state_->device = info.st_dev;
    state_->inode = info.st_ino;
    state_->created = !resume;
#endif
}

ImageFile::~ImageFile() = default;

std::uint64_t ImageFile::size() const
{
    const auto file = state_->handle();
#ifdef _WIN32
    LARGE_INTEGER info{};
    if (!::GetFileSizeEx(file, &info)) {
        win_error(::GetLastError(), "Read image or checkpoint file size");
    }
    const auto length = info.QuadPart;
#else
    struct stat info{};
    if (::fstat(file, &info) != 0) {
        posix_error(errno, "Read image or checkpoint file size");
    }
    const auto length = info.st_size;
#endif
    if (length < 0) {
        throw std::runtime_error("Image or checkpoint has an invalid size");
    }
    return static_cast<std::uint64_t>(length);
}

void ImageFile::read(std::uint64_t offset, std::span<std::byte> data)
{
    validate_extent(offset, data.size());
    const auto length = size();
    if (offset > length || data.size() > length - offset) {
        throw std::out_of_range("Image or checkpoint read exceeds file length");
    }
    const auto file = state_->handle();
#ifdef _WIN32
    seek(file, offset);
#endif
    while (!data.empty()) {
        const auto request = std::min(data.size(), block_size);
#ifdef _WIN32
        DWORD count = 0;
        if (!::ReadFile(file, data.data(), static_cast<DWORD>(request), &count, nullptr)) {
            win_error(::GetLastError(), "Read image or checkpoint file");
        }
#else
        const auto count = ::pread(file, data.data(), request, static_cast<NativeOffset>(offset));
        if (count < 0) {
            if (errno == EINTR) {
                continue;
            }
            posix_error(errno, "Read image or checkpoint file");
        }
#endif
        if (count == 0) {
            throw_short_read(offset);
        }
        const auto transferred = static_cast<std::size_t>(count);
        data = data.subspan(transferred);
        offset += transferred;
    }
}

void ImageFile::write(std::uint64_t offset, std::span<const std::byte> data)
{
    validate_extent(offset, data.size());
    const auto file = state_->handle();
#ifdef _WIN32
    seek(file, offset);
#endif
    while (!data.empty()) {
        const auto request = std::min(data.size(), block_size);
#ifdef _WIN32
        DWORD count = 0;
        if (!::WriteFile(file, data.data(), static_cast<DWORD>(request), &count, nullptr)) {
            win_error(::GetLastError(), "Write image or checkpoint file");
        }
#else
        const auto count = ::pwrite(file, data.data(), request, static_cast<NativeOffset>(offset));
        if (count < 0) {
            if (errno == EINTR) {
                continue;
            }
            posix_error(errno, "Write image or checkpoint file");
        }
#endif
        if (count == 0) {
            throw std::runtime_error("Image or checkpoint write made no progress");
        }
        const auto transferred = static_cast<std::size_t>(count);
        data = data.subspan(transferred);
        offset += transferred;
    }
}

void ImageFile::truncate(std::uint64_t length)
{
    validate_extent(length, 0);
    const auto file = state_->handle();
#ifdef _WIN32
    seek(file, length);
    if (!::SetEndOfFile(file)) {
        win_error(::GetLastError(), "Set image or checkpoint file length");
    }
#else
    while (::ftruncate(file, static_cast<NativeOffset>(length)) != 0) {
        if (errno != EINTR) {
            posix_error(errno, "Set image or checkpoint file length");
        }
    }
#endif
}

void ImageFile::flush()
{
    const auto file = state_->handle();
#ifdef _WIN32
    if (!::FlushFileBuffers(file)) {
        win_error(::GetLastError(), "Flush image or checkpoint file");
    }
#else
    while (::fsync(file) != 0) {
        if (errno != EINTR) {
            posix_error(errno, "Flush image or checkpoint file");
        }
    }
    if (state_->created && !state_->directory_flushed) {
        while (::fsync(state_->directory) != 0) {
            if (errno != EINTR) {
                posix_error(errno, "Flush new image or checkpoint directory entry");
            }
        }
        state_->directory_flushed = true;
    }
#endif
}

void ImageFile::discard_new() noexcept
{
    if (!state_->created) {
        return;
    }
#ifdef _WIN32
    FILE_DISPOSITION_INFO disposition{};
    disposition.DeleteFile = TRUE;
    ::SetFileInformationByHandle(state_->file.get(), FileDispositionInfo, &disposition,
                                 static_cast<DWORD>(sizeof(disposition)));
    state_->file.reset();
#else
    struct stat info{};
    if (::fstatat(state_->directory, state_->filename.c_str(), &info, AT_SYMLINK_NOFOLLOW) == 0 &&
        info.st_dev == state_->device && info.st_ino == state_->inode && info.st_nlink == 1) {
        ::unlinkat(state_->directory, state_->filename.c_str(), 0);
    }
    ::close(state_->file);
    state_->file = -1;
#endif
    state_->created = false;
}

} // namespace recovery
