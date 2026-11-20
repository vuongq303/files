# Advanced Recovery CLI

Công cụ console C++20 cho Windows 10/11 x64. Mở `recovery.exe` hoặc bấm đúp `run.bat` để chọn volume NTFS hoặc ảnh RAW, chọn nơi lưu và khôi phục tệp đã xóa. Các lệnh CMD và PowerShell vẫn hoạt động khi truyền đủ tham số. Các lệnh mở nguồn ở chế độ chỉ đọc.

## Biên dịch và kiểm thử

### Windows với MSYS2 UCRT64 và Ninja

Cài MSYS2, mở **MSYS2 UCRT64** và cập nhật gói. Nếu quá trình cập nhật yêu cầu đóng cửa sổ, mở lại UCRT64 trước khi tiếp tục.

```sh
pacman -Syu
pacman -S --needed mingw-w64-ucrt-x86_64-gcc mingw-w64-ucrt-x86_64-cmake mingw-w64-ucrt-x86_64-ninja
cmake -S . -B build-mingw -G Ninja -DCMAKE_CXX_COMPILER=g++ -DCMAKE_BUILD_TYPE=Release
cmake --build build-mingw --parallel
ctest --test-dir build-mingw --output-on-failure
```

Chạy các lệnh CMake từ thư mục chứa `CMakeLists.txt`. File Windows nằm tại `build-mingw\recovery.exe`. Mặc định MinGW liên kết runtime C++ vào chương trình để có thể mở `run.bat` từ Explorer.

### Windows với MinGW Makefiles

Cài thêm gói `mingw-w64-ucrt-x86_64-make` trong MSYS2 UCRT64. Mở CMD mới, đưa thư mục `ucrt64\bin` vào PATH theo vị trí cài MSYS2 và dùng một thư mục build riêng.

```cmd
set "PATH=C:\msys64\ucrt64\bin;%PATH%"
cmake -S . -B build-make -G "MinGW Makefiles" -DCMAKE_CXX_COMPILER=g++ -DCMAKE_BUILD_TYPE=Release
cmake --build build-make --parallel
ctest --test-dir build-make --output-on-failure
```

File Windows nằm tại `build-make\recovery.exe`.

### Windows với MSVC

Dùng Visual Studio 2022 hoặc Build Tools 2022 với **Desktop development with C++**, Windows SDK và CMake 3.25 trở lên.

```powershell
cmake -S . -B build -G "Visual Studio 17 2022" -A x64
cmake --build build --config Release --parallel
ctest --test-dir build -C Release --output-on-failure
.\build\Release\recovery.exe --help
```

GitHub Actions được cấu hình để biên dịch bằng MSVC x64 và chạy CTest. [Workflow Windows](.github/workflows/windows.yml)

### Linux với Ninja và G++

Các kiểm thử thao tác trên ảnh thử nghiệm hoặc trình đọc mô phỏng có kiểm soát. Trên Linux, dùng Ninja và G++ để biên dịch và chạy bộ kiểm thử.

```sh
cmake -S . -B build-ninja -G Ninja -DCMAKE_CXX_COMPILER=g++ -DCMAKE_BUILD_TYPE=Release
cmake --build build-ninja --parallel
ctest --test-dir build-ninja --output-on-failure
```

## Menu tương tác trên Windows

Ví dụ quét volume `C:` và lưu kết quả vào `D:\Recovered`:

1. Bấm đúp `run.bat` hoặc `recovery.exe`. Nếu thiếu quyền đọc volume, mở **CMD** bằng **Run as administrator** và chạy `recovery.exe` từ thư mục chứa file.
2. Chọn `1` để xem các volume NTFS, rồi nhập số cạnh volume nguồn. Có thể chọn `2` để quét ảnh RAW. Với ảnh toàn đĩa, chọn số phân vùng hiển thị. Với ảnh riêng một volume NTFS, chọn `0` ở bước phân vùng.
3. Chọn số của ổ đích hoặc gõ `D:`. Nhấn Enter để dùng `D:\Recovered` hoặc nhập đường dẫn đầy đủ khác. Công cụ kiểm tra đích và có thể tạo thư mục nếu chưa tồn tại. Khi quét một volume, đường dẫn qua junction, symbolic link hoặc mount point vẫn được kiểm tra theo volume thực. Khi quét ảnh RAW, đích phải nằm trên thiết bị khác với thiết bị chứa ảnh.
4. Chọn chế độ NTFS rồi chọn bộ lọc. Có thể tìm theo tên chứa từ khóa hoặc phần mở rộng, ví dụ `.jpg`. Bộ lọc giữ đúng ký tự Unicode và so sánh không phân biệt hoa thường đối với ASCII. Kiểm tra lại dòng **Nguồn**, **Đích** và **Chế độ** rồi chọn `1` để quét.
5. Chọn một số, nhiều số cách nhau bằng dấu phẩy, hoặc `a` cho tất cả mục trong danh sách. Dùng `n` và `p` để đổi trang, `q` để quay lại. Nếu danh sách chạm giới hạn 50.000 mục hoặc 32 MiB metadata, dùng bộ lọc hẹp hơn để xem thêm kết quả.
6. Kết quả nằm trong một thư mục `recovery-...` riêng, ví dụ dưới `D:\Recovered`. Chương trình giữ cấu trúc thư mục khi chuỗi metadata xác thực được và tên an toàn. Tệp trùng tên có hậu tố theo ID bản ghi. Tệp thiếu tên an toàn dùng tên do chương trình đặt. Nhật ký `.recovery-session.tsv` ghi trạng thái từng tệp, SHA-256 đọc lại và thống kê phiên.

Tệp đang ghi mang đuôi `.partial`. Sau khi kiểm tra kích thước và SHA-256 đọc lại, chương trình mới công bố tên cuối. Nếu có lỗi hoặc dừng bằng Ctrl+C, chương trình giữ các tệp đã hoàn tất và dọn tệp đang ghi khi có thể. Trạng thái **Đủ byte** xác nhận dữ liệu đích khớp với luồng đã trích xuất. Để xác minh nội dung trước khi xóa, cần checksum gốc. Dữ liệu trên volume đang gắn có thể thay đổi trong lúc quét. Với dữ liệu quan trọng, ưu tiên đọc từ ảnh RAW bất biến.

## Lệnh trực tiếp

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
- Mã thoát `0` khi lệnh hoàn tất, `1` khi lỗi thao tác hoặc xác minh, `2` khi sai tham số, `3` khi tạo ảnh có sector không đọc được và `130` khi nhận Ctrl+C. Hủy được kiểm tra quanh các lần đọc theo khối. Một lần đọc thiết bị đang chờ driver phản hồi có thể trì hoãn việc dừng.

## Tạo ảnh RAW và tiếp tục phiên gián đoạn

```powershell
.\build\Release\recovery.exe image --disk 2 --output 'E:\Evidence\disk2.raw' --retries 2
.\build\Release\recovery.exe image --disk 2 --output 'E:\Evidence\disk2.raw' --retries 2 --resume
.\build\Release\recovery.exe image --image 'D:\Evidence\original.raw' --output 'E:\Evidence\copy.raw'
```

- `image` sao chép theo khối từ ổ vật lý hoặc ảnh RAW. Chọn thư mục đích đã tồn tại trên thiết bị khác. Với ổ vật lý, xác nhận số thiết bị trước khi chạy và ưu tiên nguồn offline hoặc bộ chặn ghi. Với ảnh RAW, dùng `--sector-size 4096` nếu ảnh có sector logic 4 KiB.
- Giữ ảnh RAW và tệp `<output>.recovery-state.tsv` cùng nhau. Sau khi dừng bằng Ctrl+C hoặc gián đoạn, dùng lại cùng nguồn và đường dẫn đích với `--resume`. Công cụ kiểm tra định danh nguồn, kích thước, mẫu đọc ở đầu/giữa/cuối nguồn và SHA-256 của từng khối đích đã có checkpoint. Phần cuối chưa ghi checkpoint được bỏ đi và đọc lại. Các mẫu giúp phát hiện nhầm nguồn nhưng có thể bỏ sót thay đổi ở vùng khác. Chỉ dùng nguồn bất biến và chỉ sử dụng ảnh sau khi phiên hoàn tất.
- `--retries` nhận từ 0 đến 10, mặc định 2. Sector vẫn không đọc được sau các lần thử được điền byte 0. Trong mỗi dòng `D` của tệp trạng thái, cột thứ năm ghi các vùng thiếu dưới dạng `LBA_đầu:số_sector` hoặc `-` nếu đọc đủ. Khi resume, các khối đã lưu giữ nguyên, kể cả byte 0 thay thế. Phiên hoàn tất có vùng thiếu trả mã thoát `3`. Dùng `verify` để đối chiếu tệp RAW với SHA-256 do `image` xuất.

## Tìm và khôi phục tệp NTFS đã xóa

```powershell
.\build\Release\recovery.exe scan --image 'D:\Evidence\disk.raw' --partition 2
.\build\Release\recovery.exe report --image 'D:\Evidence\disk.raw' --partition 2
.\build\Release\recovery.exe recover --image 'D:\Evidence\disk.raw' --partition 2 --record 65 --destination 'E:\Recovered'
$sha = (Get-FileHash -Algorithm SHA256 'F:\Reference\document.bin').Hash
.\build\Release\recovery.exe verify --file 'E:\Recovered\document.bin' --sha256 $sha
```

- `scan` liệt kê bản ghi MFT đã xóa, kích thước, tên, đường dẫn nếu truy vết được và trạng thái dữ liệu. Dùng `--partition NUMBER` với ảnh toàn đĩa hoặc `--offset BYTES` để chỉ định byte bắt đầu của NTFS. Với ảnh riêng của phân vùng, mặc định đọc từ byte 0. Dùng cùng tùy chọn chọn phân vùng và kích thước sector cho `scan`, `report` và `recover`.
- `report` in JSON UTF-8 ra stdout gồm danh sách bản ghi, trạng thái và số bản ghi đã đọc hoặc bị lỗi. Khi lưu stdout vào tệp, hãy chọn ổ đích riêng với nguồn.
- `recover` lấy một ID bản ghi từ `scan` và ghi một tệp mới vào thư mục đích đã tồn tại trên thiết bị khác với thiết bị chứa ảnh. Công cụ từ chối nếu không xác minh được việc tách thiết bị hoặc nếu tệp đích đã tồn tại. Tên hợp lệ được giữ nguyên, các tên còn lại dùng `record-N.bin`. Hãy chọn đích khác với cả ổ gốc nếu ảnh RAW nằm trên một thiết bị trung gian.
- `verify` so SHA-256 của một tệp với giá trị 64 ký tự hex đáng tin cậy. Kết quả khác nhau trả mã thoát `1`. `recover` tự đọc lại tệp đích để đối chiếu với luồng dữ liệu đã trích xuất. Muốn xác minh tính toàn vẹn của tệp gốc, cần có checksum được lưu từ trước.

Trạng thái `ready` cho biết có thể thử trích xuất. Với dữ liệu nonresident, công cụ chỉ trích xuất khi các cluster dữ liệu vẫn được đánh dấu trống trong `$Bitmap`. Một cluster trống có thể đã bị dùng và giải phóng lại sau lần xóa ban đầu. Các bản ghi `reallocated`, `allocation_unknown`, `unsupported` hoặc `corrupt` được báo cáo và không được trích xuất. Phạm vi hiện tại là luồng DATA chính, dữ liệu resident và các runlist nonresident đọc được, với tên và đường dẫn được báo cáo khi metadata cho phép. Xử lý tệp nén, mã hóa, bố cục cần `$ATTRIBUTE_LIST` và luồng DATA có tên thuộc phạm vi mở rộng sau.

## An toàn và giới hạn

- Ổ vật lý được mở bằng quyền đọc, truy vấn thông tin bằng IOCTL đọc và kiểm tra phạm vi trước khi gửi yêu cầu I/O. Công cụ đọc theo khối và dùng offset 64-bit. Ảnh bị cắt ngắn có thể làm mất khả năng kiểm tra bảng hoặc một phần danh sách phân vùng. Nếu một lần đọc thất bại, chương trình báo lỗi và có thể đã in các khối trước đó.
- Khi làm việc với thiết bị có dữ liệu quan trọng, ưu tiên ảnh RAW hoặc bộ chặn ghi phần cứng. Nếu chuyển hướng stdout hoặc stderr sang tệp bằng shell, hãy chọn ổ đích riêng. TRIM trên SSD có thể khiến dữ liệu đã xóa không còn đọc được. BitLocker có thể khiến nội dung đọc được ở dạng mã hóa. Bad sector có thể làm lỗi hoặc kéo dài I/O.
- Phân tích phân vùng xử lý bảng MBR/EBR và GPT hiện có. GPT được kiểm tra CRC cho header và mảng mục, với giới hạn 65.536 mục và 16 MiB dữ liệu mảng. Chuỗi EBR giới hạn ở 1.024 liên kết.
- FAT32/exFAT, carving, dò phân vùng đã mất, RAID và giải mã BitLocker thuộc các giai đoạn sau.
