# FindBack 1.4.2

Cấu hình hiện tại: Supabase online, TrackAsia, Gemini trên máy chủ và thông báo đẩy FCM. Mã nguồn/APK cùng phiên bản 1.4.2 (versionCode 9).

Thông báo mới đi từ Supabase qua hàng đợi bền vững, Edge Function và FCM tới Android. Có đăng ký mã thiết bị, cập nhật mã, tách binding theo phiên/tài khoản, chặn phiên cũ, xử lý gửi trùng và retry. Trong Cài đặt có trạng thái kết nối, kiểm tra Android và thử push thực sự tới thiết bị của chính tài khoản.

Màn hình quản trị báo cáo, khóa/mở khóa tài khoản và nút Về Trang chủ sau giao nhận được giữ nguyên. Đăng nhập Google, email khôi phục/xác minh vẫn chưa cấu hình; các nút chưa hoạt động tiếp tục được ẩn.

Khóa tài khoản dịch vụ FCM chỉ ở Vault trên máy chủ. Không cần đưa khóa này vào Android Studio hoặc APK. Dự án Supabase hiện có đã được triển khai; xem START_HERE_VI.md để cài và thử.

Kết quả kiểm tra nằm trong VERIFICATION_1_4_2.json. Kiểm tra máy chủ dùng chế độ FCM validate_only, không phát thông báo tới người dùng. Kiểm tra Android dùng Robolectric; bước nhận trên điện thoại thật cần cài APK này và bấm Thử thông báo đẩy.
