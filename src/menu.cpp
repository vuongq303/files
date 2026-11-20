#include "cli.hpp"

#include "recovery/destination.hpp"
#include "recovery/ntfs.hpp"
#include "recovery/partitions.hpp"
#include "recovery/session_recovery.hpp"

#ifdef _WIN32
#include "recovery/volumes.hpp"
#include <windows.h>
#endif

#include <algorithm>
#include <chrono>
#include <iomanip>
#include <iostream>
#include <iterator>
#include <limits>
#include <numeric>
#include <optional>
#include <sstream>
#include <vector>

namespace recovery::cli {
namespace {

namespace fs = std::filesystem;

constexpr std::size_t page_size = 12;
constexpr std::size_t max_results = 50'000;
constexpr std::size_t max_result_bytes = 32 * 1024 * 1024;

class EndOfInput final : public std::exception {};

std::string display_path(const fs::path& path)
{
    const auto text = path.u8string();
    return safe_text(std::string(text.begin(), text.end()));
}

std::string_view trim(std::string_view text)
{
    const auto first = text.find_first_not_of(" \t\r\n");
    if (first == std::string_view::npos) {
        return {};
    }
    return text.substr(first, text.find_last_not_of(" \t\r\n") - first + 1);
}

std::string_view unquote(std::string_view text)
{
    if (text.size() >= 2 && text.front() == '"' && text.back() == '"') {
        return text.substr(1, text.size() - 2);
    }
    return text;
}

std::string line(std::string_view prompt)
{
    check_cancelled();
    std::cout << prompt << std::flush;
    std::string text;
#ifdef _WIN32
    const HANDLE input = GetStdHandle(STD_INPUT_HANDLE);
    DWORD mode = 0;
    if (GetConsoleMode(input, &mode) && (mode & ENABLE_LINE_INPUT) != 0) {
        std::wstring wide;
        wchar_t chars[512];
        bool too_long = false;
        for (;;) {
            DWORD count = 0;
            const BOOL ok = ReadConsoleW(input, chars, static_cast<DWORD>(std::size(chars)), &count, nullptr);
            const DWORD error = ok ? ERROR_SUCCESS : GetLastError();
            check_cancelled();
            if (!ok) {
                throw std::system_error(static_cast<int>(error), std::system_category(),
                                        "Không đọc được từ console");
            }
            if (count == 0) {
                throw EndOfInput{};
            }
            if (wide.size() + count > 32'768) {
                too_long = true;
            }
            if (!too_long) {
                wide.append(chars, count);
            }
            if (chars[count - 1] == L'\n') {
                break;
            }
        }
        if (too_long) {
            std::cout << "Dòng nhập quá dài.\n";
            return {};
        }
        const auto length = static_cast<int>(wide.size());
        const int bytes = WideCharToMultiByte(CP_UTF8, WC_ERR_INVALID_CHARS, wide.data(), length,
                                              nullptr, 0, nullptr, nullptr);
        if (bytes == 0) {
            std::cout << "Dòng nhập có ký tự Unicode không hợp lệ.\n";
            return {};
        }
        text.resize(static_cast<std::size_t>(bytes));
        if (WideCharToMultiByte(CP_UTF8, WC_ERR_INVALID_CHARS, wide.data(), length,
                                text.data(), bytes, nullptr, nullptr) != bytes) {
            throw std::runtime_error("Không chuyển đổi được dòng nhập sang UTF-8.");
        }
    } else
#endif
    {
        if (!std::getline(std::cin, text)) {
            check_cancelled();
            throw EndOfInput{};
        }
    }
    check_cancelled();
    const auto value = trim(text);
    return std::string(value);
}

std::optional<std::uint64_t> decimal(std::string_view value)
{
    if (value.empty()) {
        return std::nullopt;
    }
    std::uint64_t number = 0;
    const auto end = value.data() + value.size();
    const auto parsed = std::from_chars(value.data(), end, number);
    if (parsed.ec != std::errc{} || parsed.ptr != end) {
        return std::nullopt;
    }
    return number;
}

std::uint64_t choice(std::string_view prompt, std::uint64_t max)
{
    for (;;) {
        const auto number = decimal(line(prompt));
        if (number && *number <= max) {
            return *number;
        }
        std::cout << "Lựa chọn không hợp lệ. Nhập số từ 0 đến " << max << ".\n";
    }
}

std::string fold_ascii(std::string text)
{
    for (auto& ch : text) {
        if (ch >= 'A' && ch <= 'Z') {
            ch = static_cast<char>(ch - 'A' + 'a');
        }
    }
    return text;
}

struct Source {
    std::unique_ptr<CancellableReader> reader;
    std::string description;
    std::uint64_t offset = 0;
    std::uint64_t length = 0;
    fs::path image;
#ifdef _WIN32
    std::optional<LogicalVolumeSource> volume;
#endif

    fs::path check_destination(const fs::path& directory) const
    {
#ifdef _WIN32
        if (volume) {
            return ensure_distinct_from_volume(*volume, directory);
        }
#endif
        return ensure_existing_distinct_storage(image, directory);
    }
};

#ifdef _WIN32
bool local_volume(const LogicalVolume& volume)
{
    return volume.type == "fixed" || volume.type == "removable" || volume.type == "ramdisk";
}

void show_volume(std::size_t number, const LogicalVolume& volume)
{
    std::cout << number << ". " << volume.drive << ":  "
              << (volume.label.empty() ? "(không nhãn)" : safe_text(volume.label));
    if (!volume.filesystem.empty()) {
        std::cout << "  " << safe_text(volume.filesystem);
    }
    if (volume.size) {
        std::cout << "  " << *volume.size << " byte";
    }
    if (volume.free) {
        std::cout << "  trống " << *volume.free << " byte";
    }
    std::cout << '\n';
}

std::optional<Source> choose_volume()
{
    for (;;) {
        auto volumes = list_logical_volumes();
        std::erase_if(volumes, [](const auto& volume) {
            return !local_volume(volume) || volume.filesystem != "NTFS";
        });
        if (volumes.empty()) {
            std::cout << "Không tìm thấy volume NTFS có ký tự ổ. Bạn có thể chọn ảnh RAW.\n";
            return std::nullopt;
        }
        std::cout << "\nChọn volume NTFS nguồn (chỉ đọc)\n";
        for (std::size_t index = 0; index < volumes.size(); ++index) {
            show_volume(index + 1, volumes[index]);
        }
        const auto selected = choice("Số volume nguồn (0 quay lại): ", volumes.size());
        if (selected == 0) {
            return std::nullopt;
        }
        const char drive = volumes[static_cast<std::size_t>(selected - 1)].drive;
        try {
            auto logical = open_logical_volume(drive);
            Source source;
            source.reader = std::make_unique<CancellableReader>(std::move(logical.reader));
            source.description = std::string("Volume ") + drive + ':';
            source.length = source.reader->size();
            source.volume.emplace(std::move(logical));
            return source;
        } catch (const std::system_error& error) {
            std::cout << "Không mở được nguồn. " << safe_text(error.what()) << '\n';
            if (error.code().value() == ERROR_ACCESS_DENIED || error.code().value() == ERROR_PRIVILEGE_NOT_HELD) {
                std::cout << "Mở CMD bằng Run as administrator, sau đó chạy lại recovery.exe.\n";
            }
        } catch (const std::runtime_error& error) {
            std::cout << "Không mở được nguồn. " << safe_text(error.what()) << '\n';
        } catch (const std::invalid_argument& error) {
            std::cout << "Không mở được nguồn. " << safe_text(error.what()) << '\n';
        }
    }
}
#endif

std::optional<Source> choose_image()
{
    for (;;) {
        const auto entered = line("Đường dẫn tuyệt đối của ảnh RAW (0 quay lại): ");
        if (entered == "0") {
            return std::nullopt;
        }
        try {
            Source source;
            source.image = utf8_path(unquote(entered));
            if (!source.image.is_absolute() || entered.find('\0') != std::string::npos) {
                std::cout << "Hãy nhập đường dẫn tuyệt đối đến tệp RAW.\n";
                continue;
            }
            std::cout << "1. Sector 512 byte\n2. Sector 4096 byte\n0. Quay lại\n";
            const auto sector = choice("Kích thước sector: ", 2);
            if (sector == 0) {
                return std::nullopt;
            }
            const auto sector_size = sector == 1 ? 512u : 4096u;
            source.reader = std::make_unique<CancellableReader>(std::make_unique<ImageReader>(source.image, sector_size));
            source.length = source.reader->size();
            source.description = display_path(source.image);
            PartitionReport table;
            try {
                table = read_partitions(*source.reader);
            } catch (const std::runtime_error& error) {
                std::cout << "Không đọc được bảng phân vùng. " << safe_text(error.what()) << '\n';
            }
            for (const auto& part : table.partitions) {
                std::cout << "  " << part.number << ". LBA " << part.first_lba << "–" << part.last_lba
                          << "  " << safe_text(part.type) << "  " << safe_text(part.name) << '\n';
            }
            for (const auto& warning : table.warnings) {
                std::cout << "Lưu ý về ảnh: " << safe_text(warning) << '\n';
            }
            for (;;) {
                const auto partition = decimal(line("Số phân vùng (0 nếu ảnh là một volume NTFS): "));
                if (partition == 0) {
                    return source;
                }
                if (partition) {
                    const auto selected = std::ranges::find(table.partitions, *partition, &Partition::number);
                    if (selected != table.partitions.end()) {
                        source.offset = selected->first_lba * sector_size;
                        source.length = (selected->last_lba - selected->first_lba + 1) * sector_size;
                        source.description += " — phân vùng " + std::to_string(*partition);
                        return source;
                    }
                }
                std::cout << "Số phân vùng không có trong danh sách. Hãy thử lại.\n";
            }
        } catch (const std::logic_error& error) {
            std::cout << "Không mở được ảnh. " << safe_text(error.what()) << '\n';
        } catch (const std::runtime_error& error) {
            std::cout << "Không mở được ảnh. " << safe_text(error.what()) << '\n';
        }
    }
}

struct Destination {
    fs::path requested;
    fs::path parent;
    std::vector<fs::path> missing;
};

void require_space(const fs::path& directory, std::uint64_t bytes)
{
    const auto usage = fs::space(directory);
    if (usage.available == std::numeric_limits<std::uintmax_t>::max()) {
        throw std::runtime_error("Không xác định được dung lượng trống của đích.");
    }
    if (usage.available < bytes) {
        throw std::runtime_error("Không đủ dung lượng trống. Cần " + std::to_string(bytes) +
                                 " byte, hiện còn " + std::to_string(usage.available) + " byte.");
    }
}

Destination inspect_destination(const Source& source, const fs::path& requested)
{
    if (!requested.is_absolute() || requested.native().find(fs::path::value_type{}) != fs::path::string_type::npos) {
        throw std::invalid_argument("Hãy nhập đường dẫn đầy đủ đến thư mục đích.");
    }
    for (const auto& component : requested.relative_path()) {
        if (component == "." || component == "..") {
            throw std::invalid_argument("Hãy dùng đường dẫn đầy đủ, bỏ thành phần \".\" và \"..\".");
        }
    }
    Destination plan{requested.lexically_normal(), requested.lexically_normal(), {}};
    if (plan.parent != plan.parent.root_path() && !plan.parent.has_filename()) {
        plan.parent = plan.parent.parent_path();
        plan.requested = plan.parent;
    }
    for (;;) {
        std::error_code error;
        const auto status = fs::symlink_status(plan.parent, error);
        if (fs::exists(status)) {
            if (!fs::is_directory(plan.parent)) {
                throw std::invalid_argument("Đích hoặc thư mục cha phải là thư mục đang truy cập được.");
            }
            break;
        }
        if (error && error != std::errc::no_such_file_or_directory) {
            throw std::system_error(error, "Không kiểm tra được đường dẫn đích");
        }
        const auto parent = plan.parent.parent_path();
        const auto filename = plan.parent.filename().u8string();
        if (parent == plan.parent || parent.empty() ||
            !safe_basename(std::string(filename.begin(), filename.end()))) {
            throw std::invalid_argument("Không tìm được thư mục cha hợp lệ để tạo đích.");
        }
        plan.missing.push_back(plan.parent.filename());
        plan.parent = parent;
    }
    plan.parent = source.check_destination(plan.parent);
    require_space(plan.parent, 1);
    return plan;
}

OutputDirectory create_destination(const Source& source, const Destination& plan)
{
    OutputDirectory directory(source.check_destination(plan.parent));
    for (auto part = plan.missing.rbegin(); part != plan.missing.rend(); ++part) {
        check_cancelled();
        auto child = directory.create_child(*part);
        if (!child) {
            throw std::runtime_error("Thư mục đích xuất hiện trong lúc chuẩn bị. Hãy chọn lại.");
        }
        if (source.check_destination(child->path()) != child->path()) {
            throw std::runtime_error("Định danh thư mục đích đã thay đổi. Hãy chọn lại.");
        }
        directory = std::move(*child);
    }
    require_space(directory.path(), 1);
    return directory;
}

#ifdef _WIN32
std::optional<char> drive_letter(std::string_view text)
{
    if (text.size() != 1 && !(text.size() == 2 && text[1] == ':')) {
        return std::nullopt;
    }
    const auto letter = text.front();
    if (letter >= 'A' && letter <= 'Z') {
        return letter;
    }
    if (letter >= 'a' && letter <= 'z') {
        return static_cast<char>(letter - 'a' + 'A');
    }
    return std::nullopt;
}

std::string default_destination(char drive)
{
    return std::string(1, drive) + ":\\Recovered";
}
#endif

std::optional<Destination> choose_destination(const Source& source)
{
#ifdef _WIN32
    auto volumes = list_logical_volumes();
    std::erase_if(volumes, [](const auto& volume) { return !local_volume(volume); });
    std::cout << "\nỔ đích — chọn số hoặc nhập đường dẫn đầy đủ\n";
    for (std::size_t index = 0; index < volumes.size(); ++index) {
        show_volume(index + 1, volumes[index]);
    }
#endif
    for (;;) {
        auto entered = line("Thư mục đích (0 quay lại): ");
        if (entered == "0") {
            return std::nullopt;
        }
        try {
#ifdef _WIN32
            std::optional<char> drive = drive_letter(unquote(entered));
            if (const auto index = decimal(entered)) {
                if (*index == 0 || *index > volumes.size()) {
                    std::cout << "Không có ổ đích mang số đó.\n";
                    continue;
                }
                drive = volumes[static_cast<std::size_t>(*index - 1)].drive;
            }
            if (drive) {
                const auto proposed = default_destination(*drive);
                entered = line("Enter dùng " + proposed + ", hoặc nhập đường dẫn khác: ");
                if (entered.empty()) {
                    entered = proposed;
                } else if (entered == "0") {
                    continue;
                } else if (const auto other = drive_letter(unquote(entered))) {
                    entered = default_destination(*other);
                }
            }
#endif
            return inspect_destination(source, utf8_path(unquote(entered)));
        } catch (const std::logic_error& error) {
            std::cout << "Đích không hợp lệ. " << safe_text(error.what()) << '\n';
        } catch (const std::runtime_error& error) {
            std::cout << "Đích không hợp lệ. " << safe_text(error.what()) << '\n';
        }
    }
}

struct Filter {
    int mode;
    std::string text;

    bool matches(const NtfsDeletedFile& entry) const
    {
        if (mode == 1) {
            return true;
        }
        const auto name = fold_ascii(entry.name);
        return mode == 2 ? name.find(text) != std::string::npos : name.ends_with(text);
    }
};

std::optional<Filter> choose_filter()
{
    std::cout << "1. Tất cả tên\n2. Tên chứa từ khóa\n3. Phần mở rộng\n0. Quay lại\n";
    const auto mode = choice("Bộ lọc: ", 3);
    if (mode == 0) {
        return std::nullopt;
    }
    if (mode == 1) {
        return Filter{1, {}};
    }
    for (;;) {
        auto text = fold_ascii(line(mode == 2 ? "Từ khóa: " : "Phần mở rộng, ví dụ .jpg: "));
        if (text.empty() || (mode == 3 && (text == "." || text.find_first_of("/\\:*?") != std::string::npos))) {
            std::cout << "Bộ lọc không hợp lệ.\n";
            continue;
        }
        if (mode == 3 && text.front() != '.') {
            text.insert(text.begin(), '.');
        }
        return Filter{static_cast<int>(mode), std::move(text)};
    }
}

std::string_view entry_status(NtfsRecoveryStatus status)
{
    switch (status) {
    case NtfsRecoveryStatus::ready: return "có thể trích xuất";
    case NtfsRecoveryStatus::reallocated: return "đã cấp phát lại";
    case NtfsRecoveryStatus::allocation_unknown: return "chưa rõ cấp phát";
    case NtfsRecoveryStatus::unsupported: return "chưa hỗ trợ";
    case NtfsRecoveryStatus::corrupt: return "metadata lỗi";
    }
    return "không xác định";
}

std::vector<std::size_t> select_files(const std::vector<NtfsDeletedFile>& files)
{
    std::size_t page = 0;
    const auto pages = (files.size() + page_size - 1) / page_size;
    for (;;) {
        std::cout << "\nKết quả — trang " << page + 1 << '/' << pages << '\n';
        const auto first = page * page_size;
        for (std::size_t index = first; index < std::min(first + page_size, files.size()); ++index) {
            const auto& file = files[index];
            std::cout << index + 1 << ". [MFT " << file.record_id << "] " << file.size << " byte  "
                      << entry_status(file.status) << "  "
                      << safe_text(file.path.empty() ? file.name : file.path) << '\n';
        }
        auto text = fold_ascii(line("Nhập số, nhiều số (1,3,5), a tất cả, n trang sau, p trang trước, q quay lại: "));
        if (text == "q" || text == "0") {
            return {};
        }
        if (text == "a") {
            std::vector<std::size_t> indices(files.size());
            std::iota(indices.begin(), indices.end(), std::size_t{0});
            return indices;
        }
        if (text == "n" || text == "p") {
            if (text == "n" && page + 1 < pages) {
                ++page;
            } else if (text == "p" && page > 0) {
                --page;
            } else {
                std::cout << "Không có trang theo hướng đã chọn.\n";
            }
            continue;
        }
        std::ranges::replace(text, ',', ' ');
        std::istringstream tokens(text);
        std::vector<std::size_t> indices;
        std::string token;
        bool valid = true;
        while (tokens >> token) {
            const auto number = decimal(token);
            if (!number || *number == 0 || *number > files.size()) {
                valid = false;
                break;
            }
            indices.push_back(static_cast<std::size_t>(*number - 1));
        }
        if (valid && !indices.empty()) {
            std::ranges::sort(indices);
            indices.erase(std::unique(indices.begin(), indices.end()), indices.end());
            return indices;
        }
        std::cout << "Danh sách số không hợp lệ. Hãy chọn các số đã hiển thị.\n";
    }
}

class ScanProgress {
public:
    void show(const NtfsSummary& summary, std::uint64_t total)
    {
        const auto now = std::chrono::steady_clock::now();
        if (now - last_ < std::chrono::seconds(1) && summary.scanned < total) {
            return;
        }
        std::cout << "Đã quét " << summary.scanned << '/' << total
                  << " bản ghi MFT, tìm thấy " << summary.deleted << " tệp đã xóa";
        const auto seconds = std::chrono::duration<double>(now - start_).count();
        if (summary.scanned != 0 && summary.scanned < total && seconds >= 2) {
            const auto eta = seconds * static_cast<double>(total - summary.scanned) /
                             static_cast<double>(summary.scanned);
            std::ostringstream display;
            display << std::fixed << std::setprecision(0) << eta;
            std::cout << ", còn khoảng " << display.str() << " giây";
        }
        std::cout << ".\n" << std::flush;
        last_ = now;
    }

private:
    std::chrono::steady_clock::time_point start_ = std::chrono::steady_clock::now();
    std::chrono::steady_clock::time_point last_ = start_;
};

struct Counts {
    std::uint64_t extracted = 0;
    std::uint64_t partial = 0;
    std::uint64_t skipped = 0;
    std::uint64_t failed = 0;

    std::string_view add(SessionRecoveryStatus result)
    {
        switch (result) {
        case SessionRecoveryStatus::extracted: ++extracted; return "extracted";
        case SessionRecoveryStatus::partial: ++partial; return "partial";
        case SessionRecoveryStatus::skipped: ++skipped; return "skipped";
        case SessionRecoveryStatus::failed: ++failed; return "failed";
        }
        return "unknown";
    }

    void show(const fs::path& display_root) const
    {
        std::cout << "\nKết quả lưu tại " << display_path(display_root) << '\n'
                  << "Đủ byte: " << extracted << " | Dở: " << partial << " | Bỏ qua: "
                  << skipped << " | Thất bại: " << failed << '\n'
                  << "Đủ byte và SHA-256 đọc lại khớp với dữ liệu đã trích xuất. "
                     "Tính toàn vẹn trước khi xóa cần checksum gốc.\n";
    }
};

void append(ExclusiveOutput& log, std::string_view text)
{
    log.write(std::as_bytes(std::span(text.data(), text.size())));
}

bool selection_fits(const fs::path& root, const std::vector<NtfsDeletedFile>& files,
                    const std::vector<std::size_t>& selected)
{
    try {
        std::uint64_t needed = 0;
        for (const auto index : selected) {
            const auto& file = files[index];
            if (file.status == NtfsRecoveryStatus::ready) {
                if (file.size > std::numeric_limits<std::uint64_t>::max() - needed) {
                    throw std::runtime_error("Tổng kích thước tệp vượt giới hạn. Hãy chọn ít tệp hơn.");
                }
                needed += file.size;
            }
        }
        require_space(root, needed);
        return true;
    } catch (const std::runtime_error& error) {
        std::cout << safe_text(error.what()) << '\n';
        return false;
    }
}

void scan_and_recover(NtfsVolume& volume, SessionRecovery& session, const Filter& filter,
                      Counts& counts, ExclusiveOutput& log)
{
    std::vector<NtfsDeletedFile> files;
    std::size_t stored_bytes = 0;
    std::uint64_t matching = 0;
    ScanProgress progress;
    for (const auto& detail : volume.diagnostics()) {
        std::cout << "Lưu ý NTFS: " << safe_text(detail) << '\n';
        append(log, "warning\t" + safe_text(detail) + "\n");
    }
    std::cout << "Đang quét MFT...\n" << std::flush;
    const auto summary = volume.scan_deleted([&](const NtfsDeletedFile& file) {
        check_cancelled();
        if (filter.matches(file)) {
            ++matching;
            const auto cost = sizeof(file) + file.name.size() + file.path.size() + file.detail.size();
            if (files.size() < max_results && cost <= max_result_bytes - stored_bytes) {
                stored_bytes += cost;
                files.push_back(file);
            }
        }
        return true;
    }, [&](const NtfsSummary& current, std::uint64_t total) {
        check_cancelled();
        progress.show(current, total);
    });
    std::cout << "Quét xong. " << matching << " tệp khớp bộ lọc, " << summary.unreadable
              << " bản ghi không đọc được.\n";
    append(log, "scan\t" + std::to_string(summary.scanned) + '\t' + std::to_string(summary.deleted) +
                '\t' + std::to_string(summary.unreadable) + '\t' + std::to_string(matching) + "\n");
    if (matching > files.size()) {
        std::cout << "Chỉ giữ " << files.size()
                  << " kết quả trong bộ nhớ. Chọn bộ lọc hẹp hơn để xem các kết quả khác.\n";
    }
    if (files.empty()) {
        return;
    }
    std::vector<std::size_t> indices;
    do {
        indices = select_files(files);
        if (indices.empty()) {
            return;
        }
    } while (!selection_fits(session.root(), files, indices));

    for (const auto index : indices) {
        check_cancelled();
        const auto& file = files[index];
        std::cout << "Đang xử lý bản ghi " << file.record_id << " | đã trích xuất " << counts.extracted
                  << " tệp.\n" << std::flush;
        auto last_progress = std::chrono::steady_clock::now();
        const auto result = session.recover(volume, file, check_cancelled, [&](std::uint64_t bytes, std::uint64_t total) {
            const auto now = std::chrono::steady_clock::now();
            if (now - last_progress >= std::chrono::seconds(1)) {
                std::cout << "  Đã ghi " << bytes << '/' << total << " byte.\n" << std::flush;
                last_progress = now;
            }
        });
        const auto status = counts.add(result.status);
        std::cout << "  " << status << " — " << safe_text(result.detail);
        if (!result.relative_path.empty()) {
            std::cout << " — " << display_path(result.relative_path);
        }
        std::cout << '\n';
        append(log, "file\t" + std::to_string(result.record_id) + '\t' + std::string(status) + '\t' +
                    std::to_string(result.bytes) + '\t' + result.sha256 + '\t' +
                    display_path(result.relative_path) + '\t' + safe_text(result.detail) + "\n");
    }
}

void run_session(Source& source)
{
    std::optional<Destination> plan = choose_destination(source);
    if (!plan) {
        return;
    }
    std::cout << "1. Khôi phục tệp NTFS đã xóa\n0. Quay lại\n";
    if (choice("Chế độ quét: ", 1) == 0) {
        return;
    }
    const auto filter = choose_filter();
    if (!filter) {
        return;
    }

    NtfsVolume volume(*source.reader, source.offset, source.length);
    for (;;) {
        std::cout << "\nNguồn: " << source.description << "\nĐích: " << display_path(plan->requested)
                  << "\nChế độ: tìm tệp NTFS đã xóa\n";
#ifdef _WIN32
        if (source.volume) {
            std::cout << "Volume đang gắn có thể thay đổi trong khi quét. "
                         "TRIM, ghi đè và mã hóa có thể làm dữ liệu không còn đọc được.\n";
        }
#endif
        if (choice("1 bắt đầu, 0 quay lại: ", 1) == 0) {
            return;
        }

        try {
            const auto directory = create_destination(source, *plan);
            SessionRecovery session(directory);
            const auto display_root = plan->requested / session.root().filename();
            ExclusiveOutput log(session.directory(), ".recovery-session.tsv");
            Counts counts;
            const auto finish = [&](std::string_view end) {
                append(log, "summary\t" + std::string(end) + '\t' + std::to_string(counts.extracted) + '\t' +
                            std::to_string(counts.partial) + '\t' + std::to_string(counts.skipped) + '\t' +
                            std::to_string(counts.failed) + "\n");
                log.finish();
            };
            append(log, "source\t" + source.description + "\ndestination\t" + display_path(display_root) +
                        "\nmode\tntfs\n");
            try {
                scan_and_recover(volume, session, *filter, counts, log);
                finish("finished");
            } catch (...) {
                try {
                    finish("interrupted");
                } catch (const std::exception& error) {
                    std::cout << "Không lưu được nhật ký phiên. " << safe_text(error.what()) << '\n';
                }
                counts.show(display_root);
                throw;
            }
            counts.show(display_root);
            return;
        } catch (const fs::filesystem_error& error) {
            std::cout << "Lỗi đường dẫn hoặc quyền ghi. " << safe_text(error.what()) << '\n';
        } catch (const std::system_error& error) {
            std::cout << "Lỗi I/O. " << safe_text(error.what()) << '\n';
        } catch (const std::invalid_argument& error) {
            std::cout << "Đích không hợp lệ. " << safe_text(error.what()) << '\n';
        } catch (const std::runtime_error& error) {
            std::cout << "Không thể tiếp tục phiên. " << safe_text(error.what()) << '\n';
        }
        plan = choose_destination(source);
        if (!plan) {
            return;
        }
    }
}

} // namespace

int run_menu()
{
    std::cout << "Advanced Recovery CLI " RECOVERY_VERSION " — Khôi phục dữ liệu NTFS\n";
    try {
        for (;;) {
            std::cout << "\nMenu chính\n";
#ifdef _WIN32
            std::cout << "1. Chọn volume NTFS trên Windows\n";
#endif
            std::cout << "2. Chọn ảnh đĩa RAW\n0. Thoát\n";
            const auto mode = choice("Lựa chọn: ", 2);
            if (mode == 0) {
                return 0;
            }
            try {
                std::optional<Source> source;
                if (mode == 2) {
                    source = choose_image();
                } else {
#ifdef _WIN32
                    source = choose_volume();
#else
                    std::cout << "Đọc volume trực tiếp chỉ có trên Windows. Hãy chọn ảnh RAW.\n";
#endif
                }
                if (source) {
                    run_session(*source);
                }
            } catch (const std::logic_error& error) {
                std::cout << "Không thể mở phiên. " << safe_text(error.what()) << '\n';
            } catch (const std::runtime_error& error) {
                std::cout << "Không thể mở phiên. " << safe_text(error.what()) << '\n';
            }
        }
    } catch (const EndOfInput&) {
        std::cout << "\nĐã kết thúc nhập liệu.\n";
        return 0;
    }
}

} // namespace recovery::cli
