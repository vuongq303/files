# Advanced Recovery CLI

Công cụ dòng lệnh C++20 cho Windows 10/11 x64, chạy trong CMD hoặc PowerShell. Giai đoạn 1 cung cấp trình đọc ảnh đĩa RAW và ổ đĩa vật lý, liệt kê phân vùng MBR/GPT và xem nội dung sector. Các lệnh mở nguồn ở chế độ chỉ đọc.

## Biên dịch và kiểm thử

Cần Visual Studio 2022 hoặc Build Tools 2022 với **Desktop development with C++**, Windows SDK và CMake 3.25 trở lên. Chạy từ thư mục gốc của kho mã.

```powershell
cmake -S . -B build -G "Visual Studio 17 2022" -A x64
cmake --build build --config Release --parallel
ctest --test-dir build -C Release --output-on-failure
.\build\Release\recovery.exe --help
```

GitHub Actions được cấu hình để biên dịch bằng MSVC x64 và chạy CTest. [Workflow Windows](.github/workflows/windows.yml)

Các kiểm thử thao tác trên ảnh thử nghiệm hoặc trình đọc mô phỏng có kiểm soát. Có thể kiểm tra phần đọc ảnh và phân tích bảng phân vùng trên Linux bằng GCC hoặc Clang.

```sh
cmake -S . -B build -DCMAKE_BUILD_TYPE=Release
cmake --build build --parallel
ctest --test-dir build --output-on-failure
```

## Sử dụng

Ưu tiên dùng ảnh RAW bất biến và xác định trước kích thước sector logic của nguồn. Ảnh RAW dùng mặc định 512 byte mỗi sector. Dùng `--sector-size 4096` với ảnh từ thiết bị 4Kn. Với ổ vật lý, công cụ lấy kích thước sector logic từ Windows.

```powershell
.\build\Release\recovery.exe disks
.\build\Release\recovery.exe partitions --image 'D:\Evidence\disk.raw'
.\build\Release\recovery.exe partitions --image 'D:\Evidence\disk-4kn.raw' --sector-size 4096
.\build\Release\recovery.exe read --image 'D:\Evidence\disk.raw' --lba 0 --count 1
.\build\Release\recovery.exe partitions --disk 2
```

- `disks` liệt kê số **PhysicalDrive**, dung lượng và kích thước sector khi truy vấn được. Đọc ổ vật lý bằng `--disk NUMBER` thường cần CMD hoặc PowerShell chạy với quyền quản trị. Xác nhận số ổ trước khi mở vì Windows có thể gán lại số sau khi thiết bị được kết nối lại.
- `partitions` hiển thị số thứ tự, LBA đầu/cuối, mã loại và tên GPT khi có. Kết quả chỉ ra các bất thường phát hiện được, chẳng hạn GPT chính hỏng và phải dùng GPT dự phòng. Một bảng hợp lệ vẫn có thể đi kèm cảnh báo về mục hỏng hoặc metadata mâu thuẫn.
- `read` in dữ liệu thực dưới dạng hex, với offset byte tuyệt đối ở đầu dòng. `--lba` và `--count` nhận số nguyên hệ thập phân không âm, với `--count` tối thiểu là 1 và mặc định là 1. Vùng yêu cầu phải nằm trong các sector đầy đủ của nguồn.
- Mọi lệnh ở giai đoạn này đều có `--help`. Dữ liệu được in ra stdout. Lỗi và cảnh báo được in ra stderr.
- Mã thoát `0` khi lệnh hoàn tất, `1` khi lỗi nguồn/thao tác hoặc thiếu bảng phân vùng hợp lệ, `2` khi sai tham số và `130` khi nhận Ctrl+C. Hủy được kiểm tra quanh các lần đọc theo khối. Một lần đọc thiết bị đang chờ driver phản hồi có thể trì hoãn việc dừng.

## An toàn và giới hạn giai đoạn 1

- Ổ vật lý được mở bằng quyền đọc, truy vấn thông tin bằng IOCTL đọc và kiểm tra phạm vi trước khi gửi yêu cầu I/O. Công cụ đọc theo khối và dùng offset 64-bit. Ảnh bị cắt ngắn có thể làm mất khả năng kiểm tra bảng hoặc một phần danh sách phân vùng. Nếu một lần đọc thất bại, chương trình báo lỗi và có thể đã in các khối trước đó.
- Khi làm việc với thiết bị có dữ liệu quan trọng, ưu tiên ảnh RAW hoặc bộ chặn ghi phần cứng. Nếu chuyển hướng stdout hoặc stderr sang tệp bằng shell, hãy chọn ổ đích riêng. TRIM trên SSD có thể khiến dữ liệu đã xóa không còn đọc được. BitLocker có thể khiến nội dung đọc được ở dạng mã hóa. Bad sector có thể làm lỗi hoặc kéo dài I/O.
- Phân tích giai đoạn này giới hạn ở bảng MBR/EBR và GPT hiện có. GPT được kiểm tra CRC cho header và mảng mục, với giới hạn 65.536 mục và 16 MiB dữ liệu mảng. Chuỗi EBR giới hạn ở 1.024 liên kết.
- Tạo ảnh, resume và bản đồ bad sector thuộc giai đoạn 2. Khôi phục NTFS, FAT32/exFAT, carving, dò phân vùng đã mất, RAID và giải mã BitLocker thuộc các giai đoạn sau.
