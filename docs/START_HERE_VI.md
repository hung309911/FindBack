# Dùng FindBack 1.4.2

1. Cài `FindBack-1.4.2.apk` trên điện thoại Android 8 trở lên.
2. Bật mạng, tạo tài khoản bằng email và mật khẩu. Giữ mật khẩu của bạn để đăng nhập lại.
3. Ở Trang chủ, chọn **Báo mất đồ** hoặc **Báo nhặt đồ**. Thêm ảnh, mô tả, danh mục, thời gian và nơi mất hoặc nhặt được đồ.
4. Xem **Gợi ý ghép đồ**, tìm kiếm hoặc **Bản đồ** để tìm bài đăng phù hợp.
5. Nếu nhận ra đồ của mình, gửi yêu cầu cùng đặc điểm riêng/bằng chứng. Người nhặt được đối chiếu và đồng ý trả đồ. Dùng trò chuyện để thống nhất nơi gặp.
6. Người nhặt được xác nhận giao đồ trước; chủ sở hữu xác nhận đã nhận sau. Chỉ xác nhận khi đồ thật đã được giao nhận.
7. Thêm đồ vật trong **Thẻ QR**, chia sẻ hoặc in mã để gắn lên đồ. Người nhặt được quét bằng camera điện thoại, mở FindBack hoặc dán mã để liên hệ.

## Vị trí và bản đồ

**Dùng vị trí hiện tại** lấy vị trí điện thoại lúc bấm nút. Khi đăng bài, chọn đúng nơi mất hoặc nhặt được đồ; nếu nơi đó khác vị trí hiện tại, tìm tên địa điểm hoặc chạm bản đồ để chọn.

App sẽ hướng dẫn bật Vị trí và cấp quyền khi cần. App có thể lấy vị trí từ Google Play services hoặc dịch vụ vị trí của Android. Chỉ dùng vị trí mới trong hai phút gần nhất; không theo dõi vị trí liên tục. Bài đăng công khai chỉ có tọa độ gần đúng.

Trên Bản đồ, chấm đỏ là đồ bị mất, chấm xanh là đồ nhặt được. Bộ lọc **Trong 5 km** dùng vị trí bạn đã chọn. Bạn có thể kéo/phóng to bản đồ mà không bị kéo về khi bài đăng cập nhật. Nếu tải bản đồ thất bại, bấm **Thử lại**.

## Quản lý tài khoản và dữ liệu

Cài đặt cho phép đổi tên/ảnh đại diện, đổi giao diện sáng/tối và ngôn ngữ, quản lý thành viên đã chặn, đọc hướng dẫn, đăng xuất hoặc xóa tài khoản. Xóa tài khoản cần phiên đăng nhập mới trong vòng năm phút; đăng xuất/đăng nhập lại khi được yêu cầu.

Bài đăng, tin nhắn và thông báo trong app đồng bộ khoảng năm giây khi app đang mở và có mạng. Bạn có thể xem dữ liệu đã tải khi mất mạng; thao tác trực tuyến cần kết nối.

## Cấu hình hiện có và khả năng mở rộng

Dự án dùng backend Supabase (PostgreSQL + `pgvector` + Edge Functions); cấu hình phía Android đọc từ `config/supabase.properties` (xem file `.example`). Gemini chạy trên máy chủ, có hộp đồng ý trước khi gửi ảnh. AI hỗ trợ nhận diện và đối chiếu; không chứng minh quyền sở hữu.

Đăng nhập Google, khôi phục mật khẩu qua email và xác minh email chưa được cấu hình. Các nút chưa hoạt động được ẩn; đăng ký email/mật khẩu hiện không xác minh quyền sở hữu email. Thông báo Android và quản trị báo cáo đã được bổ sung trong bản 1.4.0.

Hệ thống hiện tải tối đa 300 bài gần nhất, 300 tin nhắn, 100 cuộc trò chuyện; cần phân trang khi mở rộng. Ảnh JPEG tối đa 6 MiB, tối đa năm ảnh/bài. Gợi ý ảnh và so ảnh có hạn mức trên máy chủ và nhà cung cấp.

## Kiểm tra sau khi cập nhật

Mở Cài đặt để xác nhận phiên bản **1.4.2**. Bản APK được giữ nguyên chứng chỉ ký so với bản 1.2.0. Nếu Android Studio trước đây ký bằng chứng chỉ khác, Android có thể yêu cầu gỡ bản đã cài. Việc gỡ sẽ xóa dữ liệu/phiên đăng nhập trên điện thoại; dữ liệu máy chủ vẫn được giữ.

Nếu lấy vị trí chưa thành công sau khi cấp quyền và bật GPS, hãy thử ở nơi thoáng và so sánh với ứng dụng bản đồ khác trên cùng điện thoại. Nếu bản đồ trắng, kiểm tra mạng rồi bấm Thử lại.

## Thông báo và quản trị

Mở Cá nhân → Cài đặt, bật Thông báo và cấp quyền Android. Chờ trạng thái **Đã kết nối thông báo đẩy**. Bấm **Thử thông báo đẩy**, sau đó bấm Home để về màn hình chính điện thoại. Máy chủ chờ khoảng năm giây cho lần kiểm tra này rồi gửi qua FCM. Mỗi thiết bị thử tối đa một lần/phút; thông báo thử không thêm vào danh sách trong app.

**Kiểm tra thông báo** tạo cảnh báo ngay trên điện thoại để kiểm tra quyền/âm thanh. **Thử thông báo đẩy** đi qua máy chủ Supabase và FCM. Đây là hai phép kiểm tra khác nhau. **Âm thanh và biểu ngữ** mở kênh FindBack trong Android. Cài đặt cũng cho biết thiết bị đang im lặng, Không làm phiền hoặc hạn chế pin.

Tin nhắn mới, yêu cầu nhận đồ, gợi ý ghép đồ và báo cáo/kết quả xử lý được gửi khi máy chủ tạo thông báo tương ứng. App hiển thị nội dung chung trên cảnh báo; mở FindBack để xem chi tiết riêng tư. Thông báo mới không cần chờ chu kỳ 15 phút. Đồng bộ nền định kỳ vẫn được giữ để bù thông báo bỏ lỡ.

Lựa chọn bật/tắt được nhớ theo tài khoản. Đăng xuất xóa cảnh báo trên máy và vô hiệu hóa phiên nhận push; lần đăng nhập mới dùng binding mới. Điện thoại cần Internet và Google Play services hoạt động. Android có thể trì hoãn; Buộc dừng app ngăn nhận cho đến khi mở lại. Xem `NOTIFICATIONS_1_4_2_VI.md`.

Đăng nhập tài khoản quản trị được gửi riêng rồi mở Cá nhân → Quản trị báo cáo. Chọn báo cáo, đọc nội dung, nhập lý do và chọn Chưa đủ cơ sở, Xác nhận vi phạm hoặc Khóa tài khoản. Khóa cần xác nhận thêm; chọn 7 ngày, 30 ngày hoặc đến khi mở khóa. Mở khóa trong danh sách tài khoản đang bị khóa. Người gửi nhận thông báo kết quả. Quản trị viên được xem mô tả bài đăng hoặc tối đa 20 tin nhắn văn bản liên quan khi gửi báo cáo; không xem bằng chứng sở hữu bí mật qua màn hình này.

Khi giao nhận đã hoàn tất, bấm Về Trang chủ; đánh giá lần hoàn trả vẫn là tùy chọn.
