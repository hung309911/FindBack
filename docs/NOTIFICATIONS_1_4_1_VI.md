# Thông báo FindBack 1.4.1

## Hiện trạng

Máy chủ lưu thông báo tin nhắn để app đọc. Khi app đang mở, app lấy dữ liệu khoảng 5 giây/lần và có thể tạo thông báo Android. Khi app không mở, WorkManager kiểm tra theo chu kỳ tối thiểu 15 phút, có thể bị Android trì hoãn vì pin/mạng. Dịch vụ đẩy tức thì chưa được cấu hình. Vì vậy, việc chỉ thấy tin khi mở app không đủ để kết luận điện thoại bị hỏng; đường nhận thông báo tức thì khi đóng app vẫn còn thiếu.

## Các lỗi đã sửa

- Giữ lựa chọn bật/tắt riêng theo tài khoản qua các lần đăng nhập; đăng xuất vẫn dừng đồng bộ và xóa cảnh báo của tài khoản trên máy.
- Tự kích hoạt khi đã có quyền Android; hỏi quyền Android 13 trở lên một lần khi phù hợp. Từ chối quyền hoặc chủ động tắt sẽ không gây hỏi lặp lại.
- Kênh mới hỗ trợ âm thanh và biểu ngữ nổi. Lựa chọn chặn hoặc tắt âm của kênh cũ được giữ, cần tự chỉnh trong Android nếu muốn bật lại.
- Dùng mốc thời gian dữ liệu máy chủ để tránh bỏ sót vì điện thoại chỉnh sai ngày giờ.
- Tách công việc nền theo tài khoản, ngăn tác vụ cũ đọc hoặc hiển thị thông báo cho phiên đăng nhập khác.
- Hiển thị tình trạng quyền, âm thanh, Không làm phiền, hạn chế pin và lần đồng bộ thành công gần nhất.

## Kiểm tra trên điện thoại

1. Cài `FindBack-1.4.1.apk`, mở app và đăng nhập.
2. Mở **Cá nhân → Cài đặt**, bật **Thông báo** và cho phép trong hộp thoại Android.
3. Bấm **Kiểm tra thông báo**, kéo thanh thông báo xuống. Nút này tạo thông báo Android trên máy ngay, không gửi tin nhắn hoặc lưu dữ liệu thử lên máy chủ.
4. Nếu có thông báo nhưng không phát âm/không hiện biểu ngữ, bấm **Âm thanh và biểu ngữ**, bật âm thanh, rung và biểu ngữ nếu máy hỗ trợ; kiểm tra âm lượng thông báo và Không làm phiền. App không tự thay lựa chọn của bạn trong Android.
5. Bấm **Đồng bộ ngay** để yêu cầu đọc thông báo mới. Kiểm tra trạng thái đồng bộ hoặc lỗi mạng hiển thị trong thẻ.
6. Để thử đồng bộ nền, để hai máy có mạng, dùng tài khoản khác gửi tin mới, đưa máy nhận về màn hình chính và chờ ít nhất một chu kỳ. Không chọn Buộc dừng trong Android. Thời điểm chạy vẫn do Android quyết định; kết quả này không chứng minh dịch vụ đẩy tức thì đã được thiết lập.

Nếu bước 3 không hiển thị dù đã bật quyền, cần biết hãng máy, phiên bản Android và trạng thái hiện trong thẻ để xác định phần cài đặt Android còn chặn. Nếu bước 3 hiển thị nhưng tin mới chỉ xuất hiện khi mở app, cần kiểm tra việc chạy nền và bổ sung dịch vụ đẩy thực sự.

## Phần còn thiếu để nhận tin ngay ngoài app

Cần một dịch vụ gửi thông báo đẩy từ máy chủ tới thiết bị, đăng ký mã thiết bị theo tài khoản, xử lý cập nhật mã và đăng xuất, cùng khóa gửi được lưu ở máy chủ. Với FCM, khóa gửi dùng tài khoản dịch vụ có quyền gửi cho dự án; `google-services.json` chỉ là cấu hình phía Android và không thay thế khóa máy chủ. Khóa Gemini và bản đồ cũng không dùng để gửi thông báo. Không đưa khóa tài khoản dịch vụ vào APK hoặc ZIP mã nguồn công khai.

Backend tài khoản, bài đăng, tin nhắn và quản trị vẫn dùng Supabase. Bản này chưa triển khai đường gửi FCM và chưa kiểm thử nhận thông báo đẩy trên điện thoại thật. Kết quả kiểm thử tự động chỉ xác nhận cách app xử lý quyền, tạo cảnh báo, tách tài khoản và chạy bộ xử lý nền trong môi trường mô phỏng.
