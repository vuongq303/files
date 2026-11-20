#pragma once

#include "recovery/reader.hpp"

#include <filesystem>
#include <memory>
#include <string>

namespace recovery::windows_storage {

// Resolves an existing directory through its handle to a local volume GUID path.
std::wstring directory_guid_path(const std::filesystem::path& directory);

std::unique_ptr<Reader> open_volume_reader(const std::filesystem::path& device, std::string label);

} // namespace recovery::windows_storage
