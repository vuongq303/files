#include "recovery/volumes.hpp"

#include "windows_storage.hpp"

#include <windows.h>

#include <array>
#include <stdexcept>
#include <string_view>
#include <system_error>
#include <utility>

namespace recovery {
namespace {

namespace fs = std::filesystem;

wchar_t normalized_letter(char drive)
{
    if (drive >= 'a' && drive <= 'z') {
        drive = static_cast<char>(drive - 'a' + 'A');
    }
    if (drive < 'A' || drive > 'Z') {
        throw std::invalid_argument("A drive letter from A to Z is required.");
    }
    return static_cast<wchar_t>(drive);
}

std::wstring root_path(wchar_t letter)
{
    return {letter, L':', L'\\'};
}

std::wstring_view volume_device(std::wstring_view guid_path)
{
    const auto end = guid_path.find(L'}', 11);
    if (end == std::wstring_view::npos || !guid_path.starts_with(L"\\\\?\\Volume{") ||
        (end + 1 < guid_path.size() && guid_path[end + 1] != L'\\')) {
        throw std::runtime_error("Could not identify a local Windows volume GUID.");
    }
    return guid_path.substr(0, end + 1);
}

std::wstring source_guid(char drive)
{
    const auto root = root_path(normalized_letter(drive));
    const auto type = ::GetDriveTypeW(root.c_str());
    if (type != DRIVE_FIXED && type != DRIVE_REMOVABLE && type != DRIVE_RAMDISK) {
        throw std::invalid_argument("Source must be a mounted local disk volume.");
    }
    const auto resolved = windows_storage::directory_guid_path(fs::path(root));
    const auto guid = volume_device(resolved);
    if (resolved.size() > guid.size() + 1) {
        throw std::invalid_argument("Source drive letter points to a directory instead of a volume root.");
    }
    return std::wstring(guid);
}

std::string utf8(std::wstring_view text)
{
    if (text.empty()) {
        return {};
    }
    const auto size = static_cast<int>(text.size());
    const int required = ::WideCharToMultiByte(CP_UTF8, 0, text.data(), size, nullptr, 0,
                                                nullptr, nullptr);
    if (required == 0) {
        throw std::system_error(static_cast<int>(::GetLastError()), std::system_category(),
                                "Convert volume metadata to UTF-8");
    }
    std::string result(static_cast<std::size_t>(required), '\0');
    if (::WideCharToMultiByte(CP_UTF8, 0, text.data(), size, result.data(), required,
                              nullptr, nullptr) != required) {
        throw std::system_error(static_cast<int>(::GetLastError()), std::system_category(),
                                "Convert volume metadata to UTF-8");
    }
    return result;
}

const char* type_name(UINT type) noexcept
{
    switch (type) {
    case DRIVE_FIXED: return "fixed";
    case DRIVE_REMOVABLE: return "removable";
    case DRIVE_REMOTE: return "network";
    case DRIVE_CDROM: return "optical";
    case DRIVE_RAMDISK: return "ramdisk";
    case DRIVE_NO_ROOT_DIR: return "unavailable";
    default: return "unknown";
    }
}

fs::path verified_destination(std::wstring_view source,
                              const fs::path& existing_directory)
{
    const auto resolved = windows_storage::directory_guid_path(existing_directory);
    const auto target = volume_device(resolved);
    const int comparison = ::CompareStringOrdinal(source.data(), static_cast<int>(source.size()),
                                                   target.data(), static_cast<int>(target.size()), TRUE);
    if (comparison == 0) {
        throw std::system_error(static_cast<int>(::GetLastError()), std::system_category(),
                                "Compare source and destination volume GUIDs");
    }
    if (comparison == CSTR_EQUAL) {
        throw std::invalid_argument("Source and destination resolve to the same volume.");
    }
    return fs::path(resolved);
}

} // namespace

std::vector<LogicalVolume> list_logical_volumes()
{
    ::SetLastError(ERROR_SUCCESS);
    const auto mask = ::GetLogicalDrives();
    if (mask == 0) {
        const auto error = ::GetLastError();
        if (error == ERROR_SUCCESS) {
            return {};
        }
        throw std::system_error(static_cast<int>(error), std::system_category(),
                                "Enumerate Windows drive letters");
    }

    std::vector<LogicalVolume> volumes;
    for (unsigned index = 0; index < 26; ++index) {
        if ((mask & (DWORD{1} << index)) == 0) {
            continue;
        }
        const auto drive = static_cast<char>('A' + index);
        const auto root = root_path(normalized_letter(drive));
        const auto type = ::GetDriveTypeW(root.c_str());
        LogicalVolume volume{drive, {}, {}, std::nullopt, std::nullopt, type_name(type)};

        // A disconnected mapped drive may block in metadata APIs.
        if (type != DRIVE_REMOTE && type != DRIVE_NO_ROOT_DIR) {
            std::array<wchar_t, MAX_PATH + 1> label{};
            std::array<wchar_t, MAX_PATH + 1> filesystem{};
            if (::GetVolumeInformationW(root.c_str(), label.data(), static_cast<DWORD>(label.size()),
                                         nullptr, nullptr, nullptr, filesystem.data(),
                                         static_cast<DWORD>(filesystem.size()))) {
                label.back() = L'\0';
                filesystem.back() = L'\0';
                volume.label = utf8(label.data());
                volume.filesystem = utf8(filesystem.data());
            }

            ULARGE_INTEGER total{};
            ULARGE_INTEGER free{};
            if (::GetDiskFreeSpaceExW(root.c_str(), nullptr, &total, &free)) {
                volume.size = total.QuadPart;
                volume.free = free.QuadPart;
            }
        }
        volumes.push_back(std::move(volume));
    }
    return volumes;
}

LogicalVolumeSource open_logical_volume(char drive)
{
    const auto letter = static_cast<char>(normalized_letter(drive));
    // A GUID device path opens the same raw volume as \\.\\X:, while pinning
    // the open to the volume resolved above even if the drive letter changes.
    const auto guid = fs::path(source_guid(letter));
    return {windows_storage::open_volume_reader(guid, std::string{letter} + ':'), guid};
}

fs::path ensure_distinct_from_volume(char drive, const fs::path& existing_directory)
{
    return verified_destination(source_guid(drive), existing_directory);
}

fs::path ensure_distinct_from_volume(const LogicalVolumeSource& source,
                                    const fs::path& existing_directory)
{
    if (source.guid.empty()) {
        throw std::invalid_argument("A loaded source volume is required for destination verification.");
    }
    const auto guid = volume_device(source.guid.native());
    if (guid.size() != source.guid.native().size()) {
        throw std::invalid_argument("The source identity is not a raw volume GUID path.");
    }
    return verified_destination(guid, existing_directory);
}

} // namespace recovery
