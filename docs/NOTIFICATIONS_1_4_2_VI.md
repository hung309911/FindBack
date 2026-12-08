# Thông báo đẩy FindBack 1.4.2

Dự án Supabase của bạn được cấu hình gửi thông báo qua FCM. Khóa tài khoản dịch vụ được lưu mã hóa trong Supabase Vault trên máy chủ, không đặt vào mã nguồn hay APK.

## Cài và kiểm tra trên điện thoại

1. Cài `FindBack-1.4.2.apk`, mở app và đăng nhập. Bản APK giữ cùng chứng chỉ ký để hỗ trợ cập nhật bản 1.4.1.
2. Vào **Cá nhân → Cài đặt**, bật **Thông báo** và cho phép Android gửi thông báo. Điện thoại cần Internet và Google Play services hoạt động.
3. Chờ dòng **Đã kết nối thông báo đẩy**. Nếu chưa kết nối, bấm **Kết nối lại thông báo đẩy**; nếu thiếu Google Play services, cài/cập nhật hoặc bật lại dịch vụ đó trên điện thoại.
4. Bấm **Thử thông báo đẩy**, sau đó bấm Home để về màn hình chính điện thoại. Lần thử có khoảng năm giây chờ để bạn rời app, rồi máy chủ gửi qua FCM. Mỗi thiết bị thử tối đa một lần/phút.
5. Khi có cảnh báo **Thông báo đẩy FindBack**, bấm để quay lại app. Dòng **Nhận thông báo đẩy gần nhất** xác nhận app đã xử lý gói đẩy. Lần thử không thêm mục vào hộp thông báo trong app.
6. Để thử tin nhắn thật, đăng nhập tài khoản khác trên máy thứ hai, mở cuộc trò chuyện và gửi tin mới. Máy nhận ở màn hình chính, có mạng và vẫn đăng nhập FindBack. Tin mới được đưa vào luồng gửi ngay, không chờ chu kỳ 15 phút.

**Kiểm tra thông báo** tạo cảnh báo ngay trên điện thoại, dùng để kiểm tra phần hiển thị/âm thanh Android. **Thử thông báo đẩy** kiểm tra luồng máy chủ → FCM → điện thoại. Hai nút kiểm tra hai phần khác nhau.

## Khi có cảnh báo nhưng không nghe âm thanh

Mở **Âm thanh và biểu ngữ** trong Cài đặt FindBack để chỉnh kênh Android. Kiểm tra âm lượng thông báo, chế độ Im lặng/Không làm phiền và lựa chọn hiện biểu ngữ trên điện thoại. Bản cập nhật giữ lựa chọn chặn/tắt âm của bạn; bật lại trong Android khi muốn nhận âm thanh.

Nếu máy hạn chế pin/chạy nền, thẻ cài đặt sẽ hiển thị hướng dẫn liên quan. Android/Google có thể trì hoãn do mạng, Doze hoặc cài đặt hãng máy; không cam kết một số giây cố định cho mọi máy. Chọn Buộc dừng trong Android ngăn nhận cho đến khi bạn mở FindBack lại. Tắt màn hình hoặc về Home khác với Buộc dừng.

## Thông báo và tài khoản

Máy chủ gửi cho thiết bị đã đăng ký của đúng người nhận. Tin nhắn, yêu cầu nhận đồ, gợi ý ghép đồ, báo cáo cần duyệt và kết quả xử lý dùng cùng luồng khi máy chủ tạo thông báo tương ứng. Cảnh báo có nội dung chung; chi tiết riêng tư vẫn đọc trong app.

Lựa chọn bật/tắt được nhớ theo tài khoản. Đăng xuất hoặc tắt thông báo vô hiệu hóa binding trên điện thoại và xóa cảnh báo. Đăng nhập lại dùng binding mới để loại bỏ gói tin đến muộn từ phiên trước. Công việc cũ không được ghi đè đăng ký của tài khoản mới. Thông báo đẩy và đồng bộ trong app dùng chung bộ lọc chống trùng.

Công việc gửi được lưu trong hàng đợi, có lease và thử lại khi dịch vụ gián đoạn. Máy chủ loại bỏ mã thiết bị bị FCM báo hết hiệu lực; phiên bị đăng xuất/hết hạn hoặc tài khoản bị khóa không đủ điều kiện gửi. Đồng bộ nền WorkManager vẫn hỗ trợ bù dữ liệu đã bỏ lỡ. Lịch sử cũ không được báo dồn khi cài cập nhật.

## Phạm vi kiểm tra

Kết quả ở `VERIFICATION_1_4_2.json`: kiểm tra quyền gửi Google ở chế độ không phát tin, kiểm tra từ Supabase đến FCM, các ca SQL trên dữ liệu cô lập, kiểm tra Android bằng Robolectric, build/lint/chữ ký APK và kiểm tra toàn vẹn ZIP. Chưa thao tác trên điện thoại thật của bạn. Bước 4 là cách xác nhận thiết bị thực tế sau khi cài APK mới.
