# Chỉnh sửa giao diện 1.3.0

- Đăng nhập: chỉ hiển thị phương thức đang hoạt động. Ẩn Google và khôi phục mật khẩu khi chưa cấu hình. Gỡ nhãn/nội dung dành cho thử nghiệm.
- Màn hình giới thiệu dùng minh họa biểu tượng; trang chủ có lời chào gọn, lối vào thẻ QR và trạng thái trống rõ ràng.
- Cài đặt và hướng dẫn được viết lại theo chức năng thật. Nhãn tiếng Việt được bổ sung, tiếng Việt là ngôn ngữ mặc định cho cài mới; tùy chọn ngôn ngữ đã lưu vẫn được giữ.
- Bản đồ có chú giải, bộ lọc đúng theo vị trí đã chọn, nút thử lại khi tải thất bại; camera không bị đặt lại khi danh sách thay đổi.
- Định vị có lỗi riêng cho thiếu quyền, GPS tắt và chưa lấy được vị trí; hỗ trợ Google Play services cùng GPS/mạng Android, chỉ dùng vị trí mới và hủy các yêu cầu khi xong/rời màn hình.
- Bài đăng của tôi hiển thị cả bài đã đóng. Chat thẻ QR không còn nút mở một bài đăng/yêu cầu không tồn tại. Gỡ nút tự thử nhận đồ trên thẻ QR của chính mình.
- Chọn nơi gặp có màn hình riêng, tìm theo tên/địa chỉ, xem giờ mở cửa và gửi gợi ý trong chat. Không dùng tọa độ mặc định để tìm gần đây hoặc tính khoảng cách khi chưa có vị trí.
- Gợi ý ghép đồ chỉ hiển thị các chỉ số đã có dữ liệu, giữ giải thích AI không chứng minh quyền sở hữu.
- Chi tiết gợi ý của người nhặt đồ mở bài đăng bị mất tương ứng, thay vì mở lại bài đăng của chính mình. Không hiển thị nút nhận đồ khi bài nhặt đồ đã đóng.
- Thao tác đã được máy chủ chấp nhận không bị báo thất bại chỉ vì tải lại dữ liệu lỗi. Bài vừa đăng có thể hiển thị từ phản hồi thành công trong lúc chờ đồng bộ.

Ảnh kiểm tra giao diện nằm trong `previews/`. Các ảnh dùng dữ liệu phục vụ kiểm tra bố cục, không tạo tài khoản hoặc bài đăng trên máy chủ.

Giới hạn kiểm tra: không truy cập trực tiếp điện thoại người dùng. Tọa độ GPS và khả năng dựng bản đồ native vẫn cần kiểm tra trên thiết bị thật.
