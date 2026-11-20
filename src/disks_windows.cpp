#include "recovery/disks.hpp"
#include "windows_storage.hpp"

#ifndef NOMINMAX
#define NOMINMAX
#endif

#include <windows.h>
#include <setupapi.h>
#include <initguid.h>
#include <winioctl.h>

#include <algorithm>
#include <cstddef>
#include <cstring>
#include <mutex>
#include <new>
#include <stdexcept>
#include <system_error>
#include <utility>

namespace recovery {
namespace {

constexpr std::size_t transfer_size = 1024 * 1024;

struct CloseFile {
    void operator()(void* handle) const noexcept {
        ::CloseHandle(handle);
    }
};

struct CloseDeviceSet {
    void operator()(void* devices) const noexcept {
        ::SetupDiDestroyDeviceInfoList(devices);
    }
};

struct FreeTransferBuffer {
    void operator()(std::byte* buffer) const noexcept {
        ::VirtualFree(buffer, 0, MEM_RELEASE);
    }
};

using File = std::unique_ptr<void, CloseFile>;
using DeviceSet = std::unique_ptr<void, CloseDeviceSet>;
using TransferBuffer = std::unique_ptr<std::byte, FreeTransferBuffer>;

struct Geometry {
    std::uint64_t size;
    std::uint32_t sector_size;
};

std::system_error windows_error(DWORD code, const std::string& operation) {
    return std::system_error(static_cast<int>(code), std::system_category(), operation);
}

File open_existing(const wchar_t* path, DWORD access, const std::string& operation) {
    HANDLE handle = ::CreateFileW(path, access, FILE_SHARE_READ | FILE_SHARE_WRITE,
                                  nullptr, OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, nullptr);
    if (handle == INVALID_HANDLE_VALUE) {
        throw windows_error(::GetLastError(), operation);
    }
    return File(handle);
}

Geometry checked_geometry(LONGLONG bytes, DWORD logical_sector, const std::string& device) {
    if (bytes <= 0 || logical_sector == 0) {
        throw std::runtime_error(device + " returned incomplete or invalid geometry");
    }
    const auto size = static_cast<std::uint64_t>(bytes);
    const auto sector_size = static_cast<std::uint32_t>(logical_sector);
    if (size % sector_size != 0) {
        throw std::runtime_error(device + " byte length is not a multiple of its logical sector size");
    }
    return {size, sector_size};
}

Geometry query_geometry(HANDLE disk, const std::string& device) {
    DISK_GEOMETRY_EX result{};
    DWORD bytes_returned = 0;
    if (!::DeviceIoControl(disk, IOCTL_DISK_GET_DRIVE_GEOMETRY_EX, nullptr, 0,
                           &result, static_cast<DWORD>(sizeof(result)), &bytes_returned, nullptr)) {
        const DWORD error = ::GetLastError();
        throw windows_error(error, device + " IOCTL_DISK_GET_DRIVE_GEOMETRY_EX");
    }

    if (bytes_returned < offsetof(DISK_GEOMETRY_EX, Data)) {
        throw std::runtime_error(device + " returned incomplete or invalid geometry");
    }
    return checked_geometry(result.DiskSize.QuadPart, result.Geometry.BytesPerSector, device);
}

DWORD query_volume_sector_size(HANDLE volume, const std::string& device) {
    STORAGE_PROPERTY_QUERY property{};
    property.PropertyId = StorageAccessAlignmentProperty;
    property.QueryType = PropertyStandardQuery;
    STORAGE_ACCESS_ALIGNMENT_DESCRIPTOR alignment{};
    DWORD returned = 0;
    if (::DeviceIoControl(volume, IOCTL_STORAGE_QUERY_PROPERTY, &property,
                          static_cast<DWORD>(sizeof(property)), &alignment,
                          static_cast<DWORD>(sizeof(alignment)), &returned, nullptr) &&
        returned >= sizeof(alignment) && alignment.BytesPerLogicalSector != 0) {
        return alignment.BytesPerLogicalSector;
    }

    DISK_GEOMETRY geometry{};
    if (!::DeviceIoControl(volume, IOCTL_DISK_GET_DRIVE_GEOMETRY, nullptr, 0,
                           &geometry, static_cast<DWORD>(sizeof(geometry)), &returned, nullptr)) {
        const auto error = ::GetLastError();
        throw windows_error(error, device + " IOCTL_DISK_GET_DRIVE_GEOMETRY");
    }
    if (returned < sizeof(geometry) || geometry.BytesPerSector == 0) {
        throw std::runtime_error(device + " returned an invalid logical sector size");
    }
    return geometry.BytesPerSector;
}

Geometry query_volume_geometry(HANDLE volume, const std::string& device) {
    GET_LENGTH_INFORMATION length{};
    DWORD returned = 0;
    if (!::DeviceIoControl(volume, IOCTL_DISK_GET_LENGTH_INFO, nullptr, 0, &length,
                           static_cast<DWORD>(sizeof(length)), &returned, nullptr)) {
        const auto error = ::GetLastError();
        throw windows_error(error, device + " IOCTL_DISK_GET_LENGTH_INFO");
    }
    if (returned < sizeof(length)) {
        throw std::runtime_error(device + " returned an invalid volume length");
    }
    return checked_geometry(length.Length.QuadPart, query_volume_sector_size(volume, device), device);
}

std::uint32_t query_disk_number(HANDLE disk) {
    STORAGE_DEVICE_NUMBER result{};
    DWORD bytes_returned = 0;
    if (!::DeviceIoControl(disk, IOCTL_STORAGE_GET_DEVICE_NUMBER, nullptr, 0,
                           &result, static_cast<DWORD>(sizeof(result)), &bytes_returned, nullptr)) {
        throw windows_error(::GetLastError(), "IOCTL_STORAGE_GET_DEVICE_NUMBER");
    }
    if (bytes_returned < sizeof(result) || result.DeviceType != FILE_DEVICE_DISK ||
        result.DeviceNumber == static_cast<DWORD>(-1)) {
        throw std::runtime_error("Interface did not return a valid physical disk number");
    }
    return static_cast<std::uint32_t>(result.DeviceNumber);
}

std::wstring device_path(HDEVINFO devices, SP_DEVICE_INTERFACE_DATA& interface_data) {
    DWORD required = 0;
    if (::SetupDiGetDeviceInterfaceDetailW(devices, &interface_data, nullptr, 0,
                                           &required, nullptr)) {
        throw std::runtime_error("Disk interface query returned an unexpected empty path");
    }
    const DWORD error = ::GetLastError();
    if (error != ERROR_INSUFFICIENT_BUFFER) {
        throw windows_error(error, "SetupDiGetDeviceInterfaceDetailW (path length)");
    }
    if (required < sizeof(SP_DEVICE_INTERFACE_DETAIL_DATA_W) || required > transfer_size) {
        throw std::runtime_error("Disk interface query returned an invalid path length");
    }

    std::vector<std::byte> storage(required);
    auto* detail = ::new (storage.data()) SP_DEVICE_INTERFACE_DETAIL_DATA_W{};
    detail->cbSize = static_cast<DWORD>(sizeof(*detail));
    if (!::SetupDiGetDeviceInterfaceDetailW(devices, &interface_data, detail, required,
                                           nullptr, nullptr)) {
        throw windows_error(::GetLastError(), "SetupDiGetDeviceInterfaceDetailW (path)");
    }

    constexpr auto path_offset = offsetof(SP_DEVICE_INTERFACE_DETAIL_DATA_W, DevicePath);
    std::wstring path((required - path_offset) / sizeof(wchar_t), L'\0');
    std::memcpy(path.data(), storage.data() + path_offset, path.size() * sizeof(wchar_t));
    const auto terminator = path.find(L'\0');
    if (terminator == 0 || terminator == std::wstring::npos) {
        throw std::runtime_error("Disk interface query returned a malformed path");
    }
    path.resize(terminator);
    return path;
}

class WindowsBlockReader final : public Reader {
public:
    WindowsBlockReader(File disk, Geometry geometry, std::string label)
        : label_(std::move(label)), disk_(std::move(disk)), geometry_(geometry) {
        if (geometry_.sector_size != 512 && geometry_.sector_size != 4096) {
            throw std::runtime_error(label_ + " has unsupported logical sector size " +
                                     std::to_string(geometry_.sector_size));
        }

        auto* buffer = static_cast<std::byte*>(
            ::VirtualAlloc(nullptr, transfer_size, MEM_COMMIT | MEM_RESERVE, PAGE_READWRITE));
        if (buffer == nullptr) {
            const DWORD error = ::GetLastError();
            throw windows_error(error, label_ + " VirtualAlloc (disk transfer buffer)");
        }
        buffer_.reset(buffer);
    }

    std::uint64_t size() const noexcept override {
        return geometry_.size;
    }

    std::uint32_t sector_size() const noexcept override {
        return geometry_.sector_size;
    }

    void read(std::uint64_t offset, std::span<std::byte> output) override {
        if (offset > size() || output.size() > size() - offset) {
            throw std::out_of_range(label_ + " read exceeds the device byte length");
        }

        // The handle uses a seek pointer and the transfer buffer is shared per reader.
        const std::lock_guard lock(read_mutex_);
        while (!output.empty()) {
            const auto leading = static_cast<std::size_t>(offset % sector_size());
            const auto wanted = std::min(output.size(), transfer_size - leading);
            const auto sectors = (leading + wanted + sector_size() - 1) / sector_size();
            const auto transfer_bytes = static_cast<DWORD>(sectors * sector_size());
            const auto aligned_offset = offset - leading;
            read_aligned(aligned_offset, transfer_bytes);

            std::memcpy(output.data(), buffer_.get() + leading, wanted);
            offset += wanted;
            output = output.subspan(wanted);
        }
    }

private:
    void read_aligned(std::uint64_t offset, DWORD length) {
        LARGE_INTEGER position{};
        position.QuadPart = static_cast<LONGLONG>(offset);
        if (!::SetFilePointerEx(disk_.get(), position, nullptr, FILE_BEGIN)) {
            const DWORD error = ::GetLastError();
            throw windows_error(error, label_ + " seek at byte " + std::to_string(offset));
        }

        DWORD bytes_read = 0;
        if (!::ReadFile(disk_.get(), buffer_.get(), length, &bytes_read, nullptr)) {
            const DWORD error = ::GetLastError();
            throw windows_error(error, label_ + " read at byte " + std::to_string(offset) +
                                           " (" + std::to_string(length) + " bytes)");
        }
        if (bytes_read != length) {
            throw std::runtime_error(label_ + " short read at byte " + std::to_string(offset) +
                                     ": expected " + std::to_string(length) + ", received " +
                                     std::to_string(bytes_read));
        }
    }

    std::string label_;
    File disk_;
    Geometry geometry_;
    TransferBuffer buffer_;
    std::mutex read_mutex_;
};

}  // namespace

DiskInventory list_physical_disks() {
    const HDEVINFO handle = ::SetupDiGetClassDevsW(&GUID_DEVINTERFACE_DISK, nullptr, nullptr,
                                                  DIGCF_PRESENT | DIGCF_DEVICEINTERFACE);
    if (handle == INVALID_HANDLE_VALUE) {
        throw windows_error(::GetLastError(), "SetupDiGetClassDevsW (disk interfaces)");
    }
    const DeviceSet devices(handle);

    DiskInventory result;
    for (DWORD index = 0; ; ++index) {
        SP_DEVICE_INTERFACE_DATA interface_data{};
        interface_data.cbSize = static_cast<DWORD>(sizeof(interface_data));
        if (!::SetupDiEnumDeviceInterfaces(devices.get(), nullptr, &GUID_DEVINTERFACE_DISK, index,
                                           &interface_data)) {
            const DWORD error = ::GetLastError();
            if (error != ERROR_NO_MORE_ITEMS) {
                result.diagnostics.push_back(windows_error(error, "SetupDiEnumDeviceInterfaces").what());
            }
            break;
        }

        try {
            const auto path = device_path(devices.get(), interface_data);
            const auto disk = open_existing(path.c_str(), 0, "CreateFileW (open existing disk interface)");
            const auto number = query_disk_number(disk.get());
            auto found = std::find_if(result.disks.begin(), result.disks.end(),
                                      [number](const PhysicalDisk& entry) {
                                          return entry.number == number;
                                      });
            if (found == result.disks.end()) {
                result.disks.push_back({number, std::nullopt, std::nullopt});
                found = result.disks.end() - 1;
            }

            if (!found->size) {
                try {
                    const auto geometry = query_geometry(disk.get(), "PhysicalDrive" + std::to_string(number));
                    found->size = geometry.size;
                    found->sector_size = geometry.sector_size;
                } catch (const std::runtime_error& error) {
                    result.diagnostics.push_back(error.what());
                }
            }
        } catch (const std::runtime_error& error) {
            result.diagnostics.push_back("Disk interface " + std::to_string(index) +
                                         ": " + error.what());
        }
    }

    std::sort(result.disks.begin(), result.disks.end(),
              [](const PhysicalDisk& first, const PhysicalDisk& second) {
                  return first.number < second.number;
              });
    return result;
}

std::unique_ptr<Reader> open_physical_disk(std::uint32_t number) {
    auto label = "PhysicalDrive" + std::to_string(number);
    const auto path = L"\\\\.\\PhysicalDrive" + std::to_wstring(number);
    auto disk = open_existing(path.c_str(), GENERIC_READ, label + " CreateFileW (read-only open)");
    const auto geometry = query_geometry(disk.get(), label);
    return std::make_unique<WindowsBlockReader>(std::move(disk), geometry, std::move(label));
}

std::unique_ptr<Reader> windows_storage::open_volume_reader(const std::filesystem::path& device,
                                                            std::string label) {
    auto volume = open_existing(device.c_str(), GENERIC_READ, label + " CreateFileW (read-only volume open)");
    if (::GetFileType(volume.get()) != FILE_TYPE_DISK) {
        throw std::runtime_error(label + " is not a block volume");
    }
    const auto geometry = query_volume_geometry(volume.get(), label);

    // The request only relaxes filesystem boundary checks on this handle. The
    // reader still refuses any request beyond the verified volume length.
    DWORD returned = 0;
    if (!::DeviceIoControl(volume.get(), FSCTL_ALLOW_EXTENDED_DASD_IO, nullptr, 0,
                           nullptr, 0, &returned, nullptr)) {
        const auto error = ::GetLastError();
        if (error != ERROR_INVALID_FUNCTION && error != ERROR_NOT_SUPPORTED) {
            throw windows_error(error, label + " FSCTL_ALLOW_EXTENDED_DASD_IO");
        }
    }

    return std::make_unique<WindowsBlockReader>(std::move(volume), geometry, std::move(label));
}

}  // namespace recovery
