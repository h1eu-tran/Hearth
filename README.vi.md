# Hearth

**Một chiếc tablet điều khiển cả nhà thông minh lẫn PC Windows.**

[English](README.md)

![Trang chủ](docs/images/home.webp)

Hearth biến tablet Android thành bảng điều khiển: hiện các thiết bị trong Home Assistant, và điều khiển PC Windows qua một chương trình nhỏ ở khay hệ thống.
App và agent nói chuyện thẳng với nhau, không cần tài khoản Hearth và không qua máy chủ Hearth nào.

## Làm được gì

- **Nhà:** đèn, quạt, máy lọc không khí, điều hòa và cảm biến từ Home Assistant, xếp theo phòng.
- **PC:** thông số máy, âm lượng và thiết bị âm thanh, media, nguồn và hẹn giờ, mở và đóng app, bật PC từ xa.
- **Phím tắt theo app đang mở:** các phím khó bấm và vùng kéo cho Premiere Pro, After Effects, Photoshop, Illustrator, Excel…
- **Cảnh và tự động:** nhiều bước trong một chạm, hoặc tự chạy theo giờ, hoàng hôn, người về nhà, app trên PC hay cảm biến bất kỳ trong Home Assistant.
- **Lịch:** Google Calendar qua Home Assistant, tạo được sự kiện mới và sự kiện lặp.
- **Mạng:** Internet, tốc độ, Tailscale và các dịch vụ của bạn.
- **Treo tường:** màn hình chờ, độ sáng theo giờ, chế độ kiosk có mã PIN.
- **Tự cập nhật:** một chạm cập nhật cả tablet và PC, giữ nguyên cài đặt.

## Cần có

- Tablet Android 12 trở lên, dùng màn ngang.
- [Home Assistant](https://www.home-assistant.io/) cho phần nhà thông minh.
- Windows 10 (2004 trở lên) hoặc Windows 11, 64-bit, cho phần PC.

Hai phần dùng riêng được. Muốn xem thử thì chưa cần gì: app mở sẵn ở chế độ demo.

## Cài đặt

1. **Tablet:** tải `hearth.apk` ở [bản phát hành mới nhất](https://github.com/h1eu-tran/Hearth/releases/latest) rồi mở để cài.
2. **PC:** tải `HearthAgent.exe` ở cùng trang, đặt vào một thư mục riêng như `C:\Hearth` rồi chạy. File chưa ký chứng chỉ Windows nên SmartScreen sẽ cảnh báo: chọn **More info → Run anyway**.
3. Làm tiếp theo [hướng dẫn cài đặt từ A đến Z](docs/SETUP.vi.md).

## Cập nhật

App và agent tự xem có bản mới vài giờ một lần và báo cho bạn. Chỉ khi bạn bấm **Cập nhật** ở **Tablet → Bảo mật** thì mới cài: PC trước, tablet sau. Agent mới không chạy được thì PC tự quay lại bản cũ.

## Bảo mật

Agent điều khiển được PC nên chỉ nhận tablet đã ghép tại PC. Đừng mở cổng 7710 ra Internet. Cách báo lỗi bảo mật: [SECURITY.md](SECURITY.md).

## Đóng góp và giấy phép

Xem [CONTRIBUTING.md](CONTRIBUTING.md), viết bằng tiếng Việt hay tiếng Anh đều được.
Mã nguồn theo [giấy phép MIT](LICENSE). Font, icon và logo của các app có điều khoản riêng, xem [THIRD_PARTY.md](THIRD_PARTY.md).
