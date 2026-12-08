# FindBack 1.4.0

## Thay đổi

- Thông báo Android từ dữ liệu Supabase: tin nhắn, yêu cầu nhận đồ, ghép đồ, báo cáo cần duyệt và kết quả xử lý. Bật trong Cá nhân → Cài đặt → Thông báo.
- Thông báo mới được tách theo tài khoản, không báo dồn lịch sử; bấm để mở nội dung, đăng xuất xóa thông báo trên máy. Nội dung riêng tư được ẩn trên màn hình khóa.
- Tài khoản quản trị với màn hình Quản trị báo cáo: đọc bằng chứng, xác nhận hoặc bác báo cáo, khóa 7/30 ngày hoặc đến khi mở khóa, mở khóa kèm lý do. Từng quyết định có nhật ký trên máy chủ.
- Báo cáo trò chuyện chỉ có thể gửi bởi người tham gia; người bị báo cáo được xác định trên máy chủ.
- Tài khoản thường không có quyền xem/hành động quản trị. Tài khoản bị khóa bị chặn truy cập dữ liệu, thao tác, ảnh và AI dù vẫn còn token cũ.
- Hoàn tất giao nhận có nút Về Trang chủ, không cần đánh giá trước.

## Cài và sử dụng

Cài FindBack-1.4.0.apk để cập nhật. Dùng lại tài khoản hiện có; dữ liệu Supabase không cần nhập lại. Sau khi đăng nhập, bật Thông báo nếu muốn nhận cảnh báo trên máy. Android 13 trở lên sẽ hỏi cấp quyền. Tài khoản quản trị được gửi ở tệp riêng, không nằm trong ZIP mã nguồn.

## Giới hạn thông báo

Khi app mở, đồng bộ khoảng 5 giây khi có mạng. Khi app đóng, WorkManager đồng bộ theo chu kỳ tối thiểu 15 phút; Android có thể trì hoãn vì pin/mạng. Buộc dừng app trong Cài đặt hệ thống sẽ ngăn đồng bộ đến khi mở lại. Đây không phải push tức thì; thông báo không được bảo đảm đúng thời điểm.

## Kiểm tra

Kết quả kiểm tra được ghi tại VERIFICATION_1_4_0.json sau khi hoàn tất. Kiểm tra quản trị tự động dùng dữ liệu cục bộ; không xử lý báo cáo hay khóa tài khoản thật trong quá trình kiểm tra. Việc triển khai không đổi gói Free.
