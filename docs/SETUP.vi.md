# Hearth: hướng dẫn cài đặt thật từ A đến Z

Hướng dẫn này đưa bạn từ "chưa có gì" đến lúc tablet điều khiển thật được PC, đèn, quạt, máy lọc khí, điều hòa và công tắc.
Làm theo thứ tự. Mỗi phần có dòng **Xong khi** để bạn biết đã đúng chưa.

> **Không bao giờ dán token, mật khẩu hay mã bí mật vào chat với Claude.**
> Mọi mã bí mật chỉ nhập trực tiếp trên tablet (được mã hóa trong kho khóa của Android) hoặc trên trang web của chính dịch vụ đó.

```
                 Internet
   ┌───────────────┴────────────────┐
   │  Oracle Cloud VM (Singapore)   │   Home Assistant (Docker)
   │  Tailscale: hearth-ha          │   ├─ Tuya (đèn, công tắc, điều hòa IR)
   └───────────────┬────────────────┘   └─ Xiaomi Home (quạt, máy lọc khí)
                   │  Tailscale (mạng riêng, không mở cổng nào ra Internet)
     ┌─────────────┴──────────────┐
  Tablet (Hearth app)  ── Wi-Fi nhà ──  PC Windows (HearthAgent.exe, cổng 7710)
     │                                      ▲
     └── Home Assistant ── Wake-on-LAN        (Blynk + ESP8266: không bắt buộc)
```

| Phần | Chi phí | Thời gian |
|---|---|---|
| 1. Xem thử app (demo) | 0 đ | 10 phút |
| 2. Oracle Cloud VM | 0 đ (cần thẻ để xác minh, đặt cảnh báo ngân sách) | 30–60 phút |
| 3. Tailscale | 0 đ (gói Personal) | 15 phút |
| 4–6. Home Assistant + Tuya + Xiaomi | 0 đ | 45 phút |
| 7–8. Agent Windows + ghép tablet | 0 đ | 15 phút |
| 9–11. Cấu hình tablet, phòng, Blynk (không bắt buộc) | 0 đ | 20 phút |
| 12. Khóa tablet vào Hearth (kiosk) | 0 đ | 10 phút |

---

## 1. Xem thử app ngay (chế độ demo)

App mới cài luôn mở ở **chế độ demo**: dữ liệu mẫu, bấm gì cũng không gửi lệnh thật. Dùng để duyệt giao diện trước.

### 1a. Tải bản có sẵn

Mở [trang phát hành mới nhất](https://github.com/h1eu-tran/Hearth/releases/latest), tải `hearth.apk` (app cho tablet) và `HearthAgent.exe` (cho PC, dùng ở phần 7).

Cách dễ nhất: mở trang đó bằng trình duyệt trên tablet, tải `hearth.apk`, chạm vào file rồi cho phép cài. Khi đó bỏ qua 1b đến 1d.

### 1b. Cài lên tablet qua USB

1. Trên tablet: **Cài đặt → Thông tin máy → Thông tin phần mềm** → chạm 7 lần vào **Số hiệu bản tạo** để bật Tùy chọn nhà phát triển.
2. **Cài đặt → Tùy chọn nhà phát triển** → bật **Gỡ lỗi USB**.
3. Trên PC cài [Android Platform Tools](https://developer.android.com/tools/releases/platform-tools) (có `adb`), giải nén, mở Terminal ở thư mục đó.
4. Cắm cáp, trên tablet chọn **Cho phép** khi hỏi. Rồi chạy:
   ```
   adb devices
   adb install -r hearth.apk
   ```

### 1c. Cài qua Wi-Fi (không cần cáp, Android 11 trở lên)

1. **Tùy chọn nhà phát triển → Gỡ lỗi không dây** → bật → **Ghép nối thiết bị bằng mã ghép nối**. Tablet hiện `IP:cổng` và mã 6 số.
2. Trên PC (cùng Wi-Fi):
   ```
   adb pair 192.168.1.50:37123      ← IP:cổng trong ô ghép nối, rồi nhập mã 6 số
   adb connect 192.168.1.50:41234   ← IP:cổng ở màn Gỡ lỗi không dây (khác cổng lúc ghép)
   adb install -r hearth.apk
   ```

### 1d. Chạy thẳng từ mã nguồn bằng Android Studio (sửa là thấy ngay)

Đây là cách "dev server" cho Android: Android Studio build và đẩy app lên tablet hoặc máy ảo, sửa giao diện Compose thì **Live Edit** cập nhật ngay trên màn hình.

1. Cài [Android Studio](https://developer.android.com/studio) bản mới nhất (đã kèm JDK 17).
2. `git clone https://github.com/h1eu-tran/Hearth.git`, rồi **File → Open** → chọn thư mục `hearth-app`. Chờ Gradle sync xong (lần đầu vài phút).
3. Chọn thiết bị ở thanh trên:
   - **Tablet thật**: cắm USB hoặc kết nối Wi-Fi như 1b/1c, tablet sẽ hiện trong danh sách.
   - **Máy ảo**: **Device Manager → + → Create Virtual Device → Tablet → Pixel Tablet**, chọn ảnh hệ thống API 35, xoay ngang.
4. Bấm ▶ **Run 'app'**.
5. Sửa giao diện: bật **Settings → Editor → Live Edit** → *Push edits automatically*. Sửa file trong `app/src/main/kotlin/dev/hearth/app/ui/` là màn hình cập nhật. Đổi logic thì bấm **Apply Changes** (Ctrl+F10) hoặc Run lại.

**Xong khi:** app mở ở màn Trang chủ với dữ liệu mẫu, vuốt hoặc bấm thanh bên để qua Phòng, PC, Cảnh, Mạng, Nút, Tablet.

---

## 2. Oracle Cloud: máy chủ miễn phí cho Home Assistant

Home Assistant (HA) là "bộ não" nói chuyện với Tuya và Xiaomi. Ta chạy nó trên máy ảo ARM miễn phí của Oracle tại Singapore (gần Việt Nam, độ trễ thấp).

### 2a. Đăng ký

1. Vào https://www.oracle.com/cloud/free/ → **Start for free**.
2. **Home Region: Singapore** (ap-singapore-1). Không đổi được sau này, nên chọn kỹ.
3. Nhập thẻ Visa/Mastercard để xác minh (có thể bị giữ tạm một khoản nhỏ rồi hoàn lại).

### 2b. Nâng lên Pay As You Go và đặt cảnh báo ngân sách

Tài khoản chỉ "Always Free" có thể bị Oracle **thu hồi máy ảo khi máy rảnh lâu**. Nâng lên Pay As You Go (PAYG) thì không bị thu hồi, và vẫn **không mất tiền** nếu chỉ dùng tài nguyên Always Free.

1. Menu ☰ → **Billing & Cost Management → Upgrade and Manage Payment** → **Upgrade to Pay As You Go**.
2. Đặt cảnh báo để không bị bất ngờ: **Billing & Cost Management → Budgets → Create Budget**
   - Target: Compartment (root), Amount: **1 USD**/tháng.
   - Alert rule: Actual spend, 50%, email của bạn.

### 2c. Tạo máy ảo

1. ☰ → **Compute → Instances → Create instance**.
2. **Name**: `hearth-ha`.
3. **Image**: *Change image* → **Canonical Ubuntu 24.04** (bản aarch64).
4. **Shape**: *Change shape* → **Ampere** → `VM.Standard.A1.Flex` → **2 OCPU, 12 GB RAM** (nằm trong hạn mức Always Free).
5. **Networking**: để mặc định (VCN mới, subnet public, gán IP public).
6. **SSH keys**: *Generate a key pair for me* → **Save private key** (giữ kỹ file `.key`).
7. **Boot volume**: 50 GB là đủ (hạn mức free tổng 200 GB).
8. **Create**.

Gặp lỗi **"Out of capacity for shape VM.Standard.A1.Flex"**: Singapore hay hết chỗ.
- Thử lại sau 10–30 phút, hoặc giờ thấp điểm (sáng sớm).
- Thử **1 OCPU / 6 GB** trước, sau đó **Edit → Shape** tăng lên 2/12 khi có chỗ.
- Tài khoản PAYG thường được cấp nhanh hơn hẳn.

### 2d. Đăng nhập vào máy ảo

Lấy **Public IP** ở trang instance. Trên PC (PowerShell):
```
ssh -i C:\đường-dẫn\ssh-key.key ubuntu@<PUBLIC_IP>
```
(Báo lỗi quyền file key: chuột phải file → Properties → Security → Advanced → bỏ thừa kế, chỉ để tài khoản của bạn.)

### 2e. Giữ máy ảo "bận" (chỉ cần nếu chưa nâng PAYG)

Bỏ qua mục này nếu đã làm 2b. Nếu vẫn ở Always Free, HA đã dùng chút CPU thường xuyên, nhưng muốn chắc thì có thể cài một tiến trình nhẹ giữ CPU trên ngưỡng rảnh. Cách đơn giản và an toàn nhất vẫn là nâng PAYG.

**Xong khi:** `ssh` vào được, gõ `uname -m` ra `aarch64`.

---

## 3. Tailscale: mạng riêng nối VM, PC và tablet

Tailscale tạo một mạng riêng mã hóa giữa các máy của bạn. Nhờ vậy tablet gọi HA ở `http://hearth-ha:8123` dù ở nhà hay ra ngoài, mà **không cần mở cổng nào ra Internet**.

1. Tạo tài khoản ở https://tailscale.com (đăng nhập bằng Google cũng được).
2. **Trên VM** (trong cửa sổ ssh):
   ```
   curl -fsSL https://tailscale.com/install.sh | sh
   sudo tailscale up --hostname=hearth-ha
   ```
   Mở đường link nó in ra để đăng nhập. Xong chạy `tailscale ip -4` để xem IP dạng `100.x.y.z`.
3. **Trên PC Windows**: tải ở https://tailscale.com/download → cài → đăng nhập cùng tài khoản.
4. **Trên tablet**: cài Tailscale từ Google Play → đăng nhập cùng tài khoản → bật.
5. Vào https://login.tailscale.com/admin/machines:
   - Ở máy `hearth-ha`: **… → Disable key expiry** (để VM không tự rời mạng sau 180 ngày).
   - Bật **MagicDNS** ở tab **DNS** nếu chưa bật (để gọi tên `hearth-ha` thay cho IP).
6. Đóng cổng không cần thiết (tùy chọn nhưng nên làm): Oracle ☰ → **Networking → Virtual cloud networks** → VCN của bạn → **Security Lists** → Default → giữ mỗi rule SSH 22. Không thêm rule 8123. Khi đã quen, bạn có thể ssh qua Tailscale (`ssh -i key ubuntu@hearth-ha`) rồi xóa luôn rule 22.

**Xong khi:** trên PC chạy `ping hearth-ha` có phản hồi.

---

## 4. Cài Home Assistant trên VM

Trong cửa sổ ssh:

```
curl -fsSL https://get.docker.com | sudo sh
sudo mkdir -p /opt/homeassistant/config
sudo tee /opt/homeassistant/compose.yaml > /dev/null <<'EOF'
services:
  homeassistant:
    container_name: homeassistant
    image: ghcr.io/home-assistant/home-assistant:stable
    volumes:
      - /opt/homeassistant/config:/config
      - /etc/localtime:/etc/localtime:ro
      - /run/dbus:/run/dbus:ro
    environment:
      TZ: Asia/Ho_Chi_Minh
    restart: unless-stopped
    privileged: true
    network_mode: host
EOF
cd /opt/homeassistant && sudo docker compose up -d
```

Ảnh Ubuntu của Oracle chặn mọi cổng vào trừ 22 bằng iptables. Tailscale thường tự mở cho mạng của nó; nếu bước dưới không vào được thì chạy:
```
sudo iptables -I INPUT -i tailscale0 -j ACCEPT
sudo apt-get install -y iptables-persistent && sudo netfilter-persistent save
```

1. Trên PC (đã bật Tailscale) mở **http://hearth-ha:8123** (lần đầu chờ 1–2 phút).
2. Tạo tài khoản quản trị, đặt vị trí nhà, múi giờ **Asia/Ho_Chi_Minh**.
3. Cập nhật sau này: `cd /opt/homeassistant && sudo docker compose pull && sudo docker compose up -d`.

**Xong khi:** thấy bảng điều khiển HA.

---

## 5. Thêm Tuya (đèn, công tắc, điều hòa IR) vào HA

Dùng tích hợp **Tuya chính thức** của HA, đăng nhập bằng mã QR từ app Smart Life, không cần tài khoản nhà phát triển Tuya.

1. Trên điện thoại mở **Smart Life** (hoặc Tuya Smart) → **Tôi / Me** → biểu tượng bánh răng ⚙ → **Tài khoản và bảo mật / Account and Security** → kéo xuống cuối, ghi lại **User Code**.
2. Trong HA: **Settings → Devices & services → Add integration → Tuya** → nhập User Code.
3. HA hiện mã QR. Trong Smart Life bấm **+** (góc trên) → **Quét / Scan** → quét mã đó → xác nhận.
4. Thiết bị Tuya hiện ra trong HA. Thêm thiết bị mới trong Smart Life sau này thì vào tích hợp Tuya → **⋮ → Reload**.

**Điều hòa qua bộ phát IR Tuya:** tùy mẫu, nó hiện thành thiết bị `climate.*` (chỉnh nhiệt độ, chế độ) hoặc không hiện gì. Nếu không có `climate`:
- Trong Smart Life tạo các cảnh **Chạm để chạy / Tap-to-Run**, ví dụ "Máy lạnh 24°C mát", "Máy lạnh tắt".
- Reload tích hợp Tuya: mỗi cảnh hiện thành `scene.*` trong HA, và Hearth thêm nó thành nút bấm (phần 10).

**Xong khi:** Settings → Devices & services → Tuya có danh sách thiết bị, bật tắt thử một đèn từ HA được.

---

## 6. Thêm Xiaomi (quạt, máy lọc khí) vào HA

Dùng tích hợp **Xiaomi Home** chính thức của Xiaomi (chạy qua cloud), cài bằng HACS.

### 6a. Cài HACS
```
sudo docker exec -it homeassistant bash -c "wget -O - https://get.hacs.xyz | bash -"
sudo docker restart homeassistant
```
Trong HA: **Settings → Devices & services → Add integration → HACS** → làm theo hướng dẫn (đăng nhập GitHub bằng mã thiết bị).

### 6b. Cài Xiaomi Home
1. **HACS** → tìm **Xiaomi Home** → **Download**. (Không thấy thì **⋮ → Custom repositories** → dán `https://github.com/XiaoMi/ha_xiaomi_home`, loại *Integration*.)
2. `sudo docker restart homeassistant`.
3. **Settings → Devices & services → Add integration → Xiaomi Home**.
4. Chọn **máy chủ** trùng vùng trong app Mi Home của bạn (Mi Home → Hồ sơ → Cài đặt → Vùng; tài khoản Việt Nam thường dùng **Singapore**).
5. Bấm link đăng nhập tài khoản Xiaomi.

**Điểm hay vướng:** sau khi đăng nhập, Xiaomi luôn đưa trình duyệt về `http://homeassistant.local:8123/...` và trang báo không mở được (vì HA của ta ở `hearth-ha`).
Cách xử lý (theo hướng dẫn chính thức của Xiaomi): trên thanh địa chỉ, **chỉ sửa phần `homeassistant.local:8123` thành `hearth-ha:8123`**, giữ nguyên phần còn lại, rồi Enter. HA nhận mã và đăng nhập xong.

6. Chọn nhà và thiết bị muốn đưa vào HA → Xong.

**Xong khi:** quạt và máy lọc khí hiện thành `fan.*` trong HA, đổi tốc độ thử được.

---

## 7. Cài agent trên PC Windows

`HearthAgent.exe` là một file chạy ở khay hệ thống, cho tablet đọc CPU/GPU/RAM, chỉnh âm lượng, media, mở app, gõ phím, tắt/ngủ máy.

1. Tải `HearthAgent.exe` (xem 1a), đặt vào một thư mục riêng, ví dụ `C:\Hearth\`. Đừng đặt trong `Program Files`, vì agent cần ghi được vào đó để tự cập nhật.
2. Chạy. Windows SmartScreen báo "Windows protected your PC" (vì file chưa ký số): **More info → Run anyway**.
3. Nếu hiện hộp thoại tường lửa: tích **Private networks**, bấm Allow.
4. Để tablet vào được cả qua Tailscale, mở PowerShell **Run as administrator**, chạy (chỉ cho mạng nội bộ và Tailscale, không cho Internet):
   ```
   New-NetFirewallRule -DisplayName "Hearth Agent" -Direction Inbound -Protocol TCP -LocalPort 7710 -RemoteAddress LocalSubnet,100.64.0.0/10 -Action Allow -Profile Any
   ```
5. Chuột phải biểu tượng tròn xanh ở khay hệ thống:
   - Tích **Chạy cùng Windows**.
   - **Cho xem trước màn hình**: tắt sẵn, bật nếu muốn xem màn PC trên tablet.
   - **Cho tắt máy / khởi động lại**, **Cho điều khiển chuột và bàn phím**: bật sẵn, tắt được bất cứ lúc nào.
6. Nhiệt độ CPU/GPU: một số máy cần chạy agent bằng quyền admin mới đọc được nhiệt độ. Không bắt buộc, chỉ thiếu số nhiệt độ.

Tệp của agent: cài đặt `%APPDATA%\Hearth\agent.json`, log `%LOCALAPPDATA%\Hearth\agent.log`, chứng chỉ HTTPS `%LOCALAPPDATA%\Hearth\agent-cert.bin` (khóa bằng Windows DPAPI).

### 7a. Wake-on-LAN (để bật PC từ xa)
- BIOS/UEFI: bật **Wake on LAN / Power On By PCI-E**.
- Windows: **Device Manager → card mạng → Properties**
  - Tab **Advanced**: *Wake on Magic Packet* = Enabled.
  - Tab **Power Management**: tích *Allow this device to wake the computer* và *Only allow a magic packet*.
- **Control Panel → Power Options → Choose what the power buttons do** → bỏ tích **Turn on fast startup**.
- Đặt IP tĩnh cho PC (trong router: DHCP reservation) để tablet luôn tìm thấy.
- Trong HA: **Settings → Devices & services → Add integration → Wake on LAN**, nhập MAC của PC. HA phải nằm **trong mạng nhà** thì gói Wake-on-LAN mới tới được PC; HA trên VM ở xa không làm được việc này.
- Trên tablet: màn **PC → biểu tượng bánh răng (Thiết lập PC)**, nhập **MAC** và **IP tĩnh** của PC. Nút **Bật PC** gửi lệnh qua HA, và gửi thêm từ tablet khi tablet ở nhà.

**Xong khi:** mở `https://localhost:7710/v1/health` trên trình duyệt PC (bỏ qua cảnh báo chứng chỉ) thấy `{"ok":true,...}`.

### 7b. Đưa PC vào Home Assistant qua MQTT
1. HA cần có tích hợp **MQTT** trỏ tới broker `192.168.1.10`, và broker có user `mqtt-agent`.
2. Chuột phải biểu tượng agent → **Mở thư mục cài đặt**, mở `agent.json`, điền mật khẩu vào phần `mqtt`, lưu lại:
   ```
   "mqtt": { "host": "192.168.1.10", "port": 1883, "user": "mqtt-agent", "password": "…", "discoveryPrefix": "homeassistant", "intervalSec": 30 }
   ```
   File này chỉ nằm trên PC của bạn, đừng đưa lên GitHub hay gửi qua chat.
3. Chuột phải agent → **Đọc lại cài đặt MQTT**. Dòng *Home Assistant* trong menu phải đổi thành **đã kết nối**.
4. HA → **Settings → Devices & services → MQTT**: có thiết bị mang tên PC, gồm CPU, RAM, từng ổ đĩa, thời gian đã bật và 4 nút Khóa máy, Ngủ, Khởi động lại, Tắt máy.

Lần đầu có mật khẩu, agent tự bật **Chạy cùng Windows** (chạy ngầm sau khi bạn đăng nhập Windows). Khi PC tắt hay mất điện, HA báo offline, chậm nhất khoảng 30 giây. Bỏ tích **Cho tắt máy / khởi động lại** thì cả 4 nút đều bị từ chối. Cổng 1883 không mã hóa và ai đăng nhập được broker cũng tắt được PC, nên chỉ để broker trong mạng nhà.

---

## 8. Chuyển app sang chế độ thật và ghép với PC

1. Trên tablet: **Tablet → Bảo mật → Chế độ demo** → tắt → xác nhận. App khởi động lại, trống trơn (cấu hình thật lưu riêng, không lẫn dữ liệu mẫu).
2. Trên PC: chuột phải biểu tượng agent → **Ghép tablet (mã QR)…**. Cửa sổ hiện mã QR và mã 6 số.
3. Trên tablet: **Tablet → Kết nối → Quét mã QR** → cho phép camera → quét.
   - Không quét được: bấm **Nhập tay**, gõ IP mạng nhà, mã ghép và SHA-256 hiện trong cửa sổ trên PC.
4. Thành công: tablet báo đã ghép, tab **PC** hiện CPU/RAM thật. Mã QR tự đổi sau mỗi lần ghép, và PC báo tên thiết bị vừa ghép.

PC chỉ nhận ghép khi cửa sổ mã QR đang mở, tối đa 10 phút; hết giờ thì bấm **Tạo mã mới**.

App tự dùng IP mạng nhà khi ở nhà và IP Tailscale khi ra ngoài (mã QR mang cả hai).

Nút loa ở thẻ *Đang phát* mở danh sách loa và tai nghe của PC: chạm để chuyển, bấm bút chì để đặt tên dễ nhớ hoặc ẩn thiết bị không dùng.

**Xong khi:** tab PC hiện số liệu thật, chỉnh âm lượng trên tablet thấy PC đổi theo.

---

## 9. Điền kết nối trên tablet

Vào **Tablet → Kết nối**:

| Ô | Điền gì |
|---|---|
| Home Assistant: Địa chỉ | `http://hearth-ha:8123` (hoặc `http://100.x.y.z:8123` nếu chưa bật MagicDNS) |
| Mã truy cập dài hạn | Xem cách lấy ngay dưới |
| Wi-Fi ở nhà | Tên Wi-Fi nhà bạn (để biết lúc nào dùng IP nhà và Wake-on-LAN) |
| Vĩ độ / kinh độ | Vị trí nhà, dùng cho thời tiết và giờ mặt trời mọc/lặn |

**Lấy mã truy cập HA ngay trên tablet** (khỏi phải gõ chuỗi dài):
1. Trên tablet mở Chrome (Tailscale đang bật) → `http://hearth-ha:8123` → đăng nhập.
2. Bấm tên bạn (góc dưới trái) → tab **Security** → **Long-lived access tokens → Create token** → đặt tên "Hearth tablet" → **Copy**.
3. Quay lại Hearth → dán vào ô **Mã truy cập dài hạn** → **Lưu**. Mã được mã hóa trong kho khóa của tablet; app không bao giờ hiện lại.

**Xong khi:** thanh trạng thái báo Home Assistant đã kết nối.

---

## 10. Thêm phòng và thiết bị

Vào **Tablet → Phòng & thiết bị** (hoặc ở tab **Phòng** bấm **Sửa phòng**). Trang có 3 cột:

1. **Phòng**: bấm **Phòng mới**, gõ tên, chọn biểu tượng, **Lưu**. Mỗi phòng có:
   - mũi tên ▲▼ để đổi thứ tự (thứ tự này là thứ tự các trang ở tab Phòng),
   - ✏ để đổi tên và biểu tượng,
   - 🗑 để xóa. Thiết bị trong phòng bị xóa được chuyển sang phòng liền trên; nếu là phòng cuối cùng thì các ô bị gỡ khỏi tablet (thiết bị trong HA không sao).
2. **Thiết bị trong phòng**: chạm một phòng ở cột 1 để xem. Mỗi thiết bị có ⭐ (hiện ở **Trang chủ**) và nút **Sửa thiết bị** để đổi tên, loại, phòng, số mức gió của quạt, hoặc gỡ khỏi tablet. Trong form này bấm **Lưu** mới giữ thay đổi; đóng khi chưa lưu thì app hỏi lại.
3. **Home Assistant**: bấm **Tải** để thấy các thiết bị HA có. App gom các entity của cùng một máy thành một ô: máy lọc không khí kèm PM2.5, nhiệt độ, lõi lọc, khóa trẻ em; quạt kèm số mức gió, chế độ, đảo gió, đèn. Các cảnh IR của điều hòa Tuya được gom thành một điều khiển có nút Bật, Tắt và hẹn giờ; nếu phòng đó có đúng một máy lạnh `climate` thì các nút hẹn giờ nằm luôn trong ô máy lạnh. Bấm **Thêm** từng cái, hoặc **Thêm cả …** để thêm tất cả thiết bị chính.

Chỉ có 1 phòng cũng được: tab Phòng hiện thẳng phòng đó, không có thanh chọn trang.
Phòng và thiết bị được lưu trong cấu hình của app và nằm trong file sao lưu.

Mọi thay đổi ở các trang **Cảnh**, **Nút bấm** và **Tablet** tự lưu. Góc trên của trang cho biết tình trạng: *Đang lưu…*, *Đã lưu lúc 20:15*, hoặc chữ đỏ *Chưa lưu được, chạm để thử lại*. Riêng mã bí mật và các form có nút **Lưu** thì phải bấm nút.

Mẹo: đặt tên thiết bị gọn trong HA (Settings → Devices → chọn thiết bị → ✏) trước khi thêm, vì Hearth lấy tên từ HA.

**Xong khi:** tab **Phòng** có các phòng, chạm một ô đèn là đèn thật bật/tắt, giữ lâu để chỉnh độ sáng, màu, tốc độ quạt, nhiệt độ.

### Bước tùy chỉnh và tự động

**Cảnh → Các bước → Thêm bước** có mấy loại cần app Hearth Agent bản mới trên PC:

- **Mở trên PC**, **Đóng trên PC**: chọn app từ danh sách đọc thẳng từ PC. Đóng là tắt hẳn mọi tiến trình của app, như End task trong Task Manager, kể cả phần còn chạy dưới khay hệ thống. App được báo trước 3 giây để tự thoát, nhưng việc chưa lưu vẫn có thể mất. Web app cài từ Chrome, Edge, Brave… cũng có trong danh sách, kèm chữ *(web)*; đóng web app chỉ đóng cửa sổ của nó, không tắt trình duyệt. Game của Riot (LOL, Valorant…) có mục riêng, mở thẳng game thay vì chỉ mở Riot Client.
- **Tùy chỉnh**: mở link web, nhấn phím, gõ chữ, điều khiển nhạc, chạy script/cảnh/nút hoặc gửi thông báo qua Home Assistant, hiện thông báo trên tablet. Nhấn phím và gõ chữ đi vào cửa sổ đang ở trước. Đừng để mật khẩu trong bước gõ chữ, vì nội dung này nằm trong file sao lưu.

- **Nếu**: chọn điều kiện (PC, thiết bị đang bật hay tắt, khung giờ, Internet, tablet ở nhà), rồi thêm bước cho **Thì** và **Không thì**. Phải đúng *tất cả* điều kiện thì mới chạy phần **Thì**. App xét điều kiện đúng lúc đến lượt bước đó, nên thấy được kết quả của các bước trước. Thiết bị mất kết nối thì không tính là đang bật, cũng không tính là đang tắt, nên sẽ chạy **Không thì**. File sao lưu có bước Nếu chỉ mở được bằng app bản này trở lên.

**Cảnh → Tự động → Tự động mới** có hai trang:

1. **Khi nào**: giờ, hoàng hôn, có người về nhà hay rời nhà, thiết bị bật tắt, app trên PC mở hay đóng, pin và sạc của tablet, Internet, hoặc bất kỳ cảm biến nào trong Home Assistant. Phần **Chỉ khi** ở dưới là điều kiện thêm, để trống cũng được.
2. **Làm gì**: chọn một cảnh đã tạo, hoặc **Nhóm hành động mới** để tự thêm từng bước (có cả **Nếu**) mà không cần tạo cảnh, hoặc **Báo cho tôi**. Tên để trống thì app đặt theo trang Khi nào.

Vài điều cần biết:

- Tự động chạy lúc điều kiện *vừa* đúng. Điều kiện đã đúng sẵn khi mở app hoặc khi nối lại mạng thì không chạy.
- Một tự động nghỉ 5 phút sau mỗi lần chạy.
- "Về nhà" và "rời nhà" cần app Home Assistant trên điện thoại, đã gắn với một người trong **Cài đặt → Mọi người** của HA.
- Điện thoại có app Home Assistant cũng thêm được thành một ô: **Tablet → Phòng và thiết bị → Tải → Thêm**. Ô này cho biết ở nhà hay đi vắng, pin, bước chân, chế độ tập trung và bộ nhớ trống. Địa chỉ, tên Wi-Fi và dữ liệu sức khỏe không hiện, vì ai đứng trước tablet cũng đọc được.
- Nhập file sao lưu thì các tự động và lịch có bước gõ phím, mở app, mở link trên PC, chạy script hoặc chạy nút sẽ tắt sẵn. Xem lại rồi bật từng cái.
- Tablet phải bật và app phải đang chạy.

**Tự động của Home Assistant** hiện ở cuối cùng trang đó, dưới mục **Từ Home Assistant**, mỗi ô có nhãn *Home Assistant*. App tự lấy danh sách, không cần nhập tay. Ở đây bạn bật, tắt hoặc bấm **Chạy ngay** được; muốn sửa nội dung thì sửa trong HA. Chúng chạy trong HA nên tablet tắt vẫn chạy. Bật hay tắt ở đây là đổi luôn trong HA, và **Chạy ngay** bỏ qua các điều kiện của tự động đó. Cái nào bị ẩn trong HA thì không hiện.

### Lịch Google trên tablet
1. Trong HA: **Settings → Devices & services → Add integration → Google Calendar**, đăng nhập theo hướng dẫn của HA. Mỗi lịch thành một entity `calendar.…`.
2. Không cần nhập gì thêm trên tablet: app dùng mã truy cập Home Assistant đã có. Mục **Lịch** ở thanh bên trái hiện sự kiện 7 ngày tới, chạm vào để xem mô tả và địa điểm.
3. Bấm **Thêm** để tạo sự kiện. Mục **Lặp lại** có sẵn hằng ngày, hằng tuần, hằng tháng, hằng năm, thứ 2 đến thứ 6, và **Tùy chỉnh** (mỗi mấy ngày/tuần/tháng/năm, vào thứ nào, dừng sau bao nhiêu lần). Khi xóa sự kiện lặp, chọn **Xóa lần này** hoặc **Xóa cả chuỗi** (giữ nút để xác nhận; xóa cả các lần đã qua, không hoàn tác được).
4. Bật hay tắt từng lịch ở **Tablet → Lịch**. Màn hình chờ hiện lưới tháng và 4 sự kiện gần nhất.
5. Lịch tự tải lại mỗi 5 phút (mỗi phút khi đang lỗi) và khi mở lại app. Mất kết nối thì app giữ dữ liệu cũ và ghi "Cập nhật lúc HH:mm". Dữ liệu này chỉ nằm trong bộ nhớ, nên khởi động lại app khi đang mất mạng thì lịch trống cho tới khi có mạng.

---

## 11. Blynk và ESP8266 (không bắt buộc)

Nếu đã bật được PC qua Home Assistant (phần 7a) thì **bỏ qua phần này được**. Blynk chỉ còn thêm: một đường bật PC dự phòng, cách tắt PC khi agent không chạy, và cách biết PC bật hay tắt khi bạn ở ngoài mà PC không có ổ cắm đo điện. Muốn thôi dùng: **Thiết lập PC → Blynk → Xóa** token.

App dùng đúng sketch ESP hiện tại của bạn, **không cần nạp lại firmware**:
- Ghi `1` vào **V0** → ESP gửi Wake-on-LAN. Ghi `0` → ESP gửi lệnh tắt máy qua UDP 49999.
- ESP tự ghi trạng thái thật vào V0, chuỗi trạng thái mạng vào V2.

Vào màn **PC → biểu tượng bánh răng (Thiết lập PC)**:

| Ô | Điền gì |
|---|---|
| Máy chủ Blynk | `https://blynk.cloud`. Nếu báo lỗi kết nối, thử `https://sgp1.blynk.cloud` (vùng Singapore) |
| Auth token của thiết bị | Blynk Console → Devices → thiết bị ESP → **Device info** → Auth token (cùng token đang nằm trong sketch). Mở Blynk Console trên Chrome của tablet rồi copy, dán vào ô, bấm Lưu |
| Chân bật/tắt | `V0` |
| Chân trạng thái | `V2` |
| Đọc Blynk mỗi | 2 phút (mặc định) |
| Tên PC, IP PC, MAC | IP tĩnh và MAC card mạng của PC (dùng để ping và gửi Wake-on-LAN) |

**Về hạn mức Blynk Free (30.000 tin/tháng):** app chỉ hỏi Blynk khi agent trên PC không trả lời (tức PC đang tắt), và hỏi ping trong mạng nhà trước. Đọc mỗi 2 phút tối đa khoảng 22.000 lượt/tháng nếu PC tắt cả tháng. Sketch ESP của bạn cũng gửi tin định kỳ (V0, V2, V3), nên nếu Blynk báo gần hết hạn mức thì tăng lên 5 phút.

### Chương trình nghe trên PC cho ESP (UDP 49999)

ESP cần một thứ trên PC trả lời `PONG` khi nó hỏi `PING_PC_STATUS`, và tắt máy khi nhận `SHUTDOWN_PC_NOW`. Có 2 cách:

- **Giữ chương trình nghe cũ** bạn đang chạy: không làm gì thêm. Để tắt sẵn mục *Trả lời ESP cũ* trong agent (hai chương trình không dùng chung được cổng 49999).
- **Thay bằng agent Hearth** (gọn hơn, một chương trình):
  1. Tắt chương trình nghe cũ và gỡ nó khỏi khởi động cùng Windows (Task Manager → Startup, hoặc Task Scheduler nếu bạn đặt ở đó).
  2. Chuột phải agent → tích **Trả lời ESP cũ (UDP 49999)**.
  3. Cho phép UDP 49999 từ mạng nhà:
     ```
     New-NetFirewallRule -DisplayName "Hearth ESP" -Direction Inbound -Protocol UDP -LocalPort 49999 -RemoteAddress LocalSubnet -Action Allow -Profile Any
     ```
  Lưu ý: giao thức cũ này không có mật khẩu, ai trong mạng Wi-Fi nhà gửi đúng chữ là tắt được PC. Agent giới hạn 1 lần tắt mỗi 30 giây và cho 5 giây chờ.

**Xong khi:** tắt PC, chờ 1–2 phút, tab PC báo "Đã tắt"; bấm **Bật máy** thì PC khởi động.

---

## 12. Khóa tablet vào Hearth (kiosk, Device Owner)

Kiosk làm tablet chỉ chạy Hearth: không thoát ra màn hình chính, không kéo thanh thông báo. Thoát cần mã PIN.

1. Trong Hearth: **Tablet → Bảo mật → Đặt PIN** (4–8 số). Làm bước này trước.
2. Android chỉ cho đặt Device Owner khi tablet **chưa có tài khoản nào**. Vào **Cài đặt → Tài khoản** → tạm xóa mọi tài khoản (Google, Samsung…). Thêm lại được sau khi xong.
3. Kết nối adb (1b hoặc 1c) rồi chạy:
   ```
   adb shell dpm set-device-owner dev.hearth/.app.HearthAdmin
   ```
   Thành công in ra `Success: Device owner set to package dev.hearth`.
4. Khởi động lại Hearth. Mục Kiosk báo **Đang khóa vào Hearth**. Android có thể hỏi chọn ứng dụng màn hình chính: chọn **Hearth → Luôn luôn**.
5. Thêm lại tài khoản Google nếu muốn.

Thoát tạm (để vào Cài đặt): **Tablet → Bảo mật → Thoát kiosk tạm thời** → nhập PIN.
Gỡ hẳn: **Gỡ kiosk hẳn (bỏ Device Owner)** → nhập PIN. Sau đó gỡ app như bình thường được.

Lỗi thường gặp khi chạy lệnh dpm:
- `Not allowed to set the device owner because there are already some accounts`: còn tài khoản, xóa hết ở bước 2 (kể cả tài khoản trong Samsung, Xiaomi…).
- `already several users`: tablet có nhiều người dùng hoặc Không gian thứ hai/Thư mục bảo mật; xóa chúng trước.

---

## 13. Sao lưu

**Tablet → Bảo mật → Xuất file**: lưu toàn bộ phòng, thiết bị, cảnh, nút, lịch ra file JSON. File **không chứa** token hay mật khẩu; nhập lại trên tablet mới thì phải nhập lại các mã bí mật.

Khi nhập file, app liệt kê mọi địa chỉ khác với hiện tại (Home Assistant, agent trên PC, Blynk, và nơi các nút hay dịch vụ gửi khóa tới). Chỉ bật địa chỉ bạn nhận ra: địa chỉ không bật thì kết nối giữ như cũ, còn nút và dịch vụ vào mà không kèm khóa. Nhập trên tablet mới thì mọi địa chỉ đều là mới, nên cần bật từng cái.

---

## Cập nhật lên bản mới

App và agent tự xem có bản mới vài giờ một lần và báo cho bạn. Muốn cài thì vào **Tablet → Bảo mật → Cập nhật**: PC cập nhật trước, tablet sau. Cài đặt, ghép nối và token giữ nguyên.

- Lần đầu Android hỏi quyền cài ứng dụng: bật cho Hearth rồi bấm **Cập nhật** lại. Các lần sau không hỏi nữa. Tablet ở chế độ kiosk thì không hỏi lần nào.
- Cài xong, nếu Hearth không tự mở lại thì chạm vào thông báo hoặc biểu tượng của app.
- Chỉ cập nhật PC: chuột phải biểu tượng agent → **Kiểm tra bản mới**. Agent mới không chạy được thì PC tự quay lại bản cũ.
- **Đang dùng bản trước 0.2:** cài tay một lần cuối, vì bản đó chưa có phần tự cập nhật. Cài đè `hearth.apk` lên app cũ (đừng gỡ app, gỡ là mất dữ liệu), thoát agent rồi thay `HearthAgent.exe`.

---

## 14. Kiểm tra nhanh khi có trục trặc

| Hiện tượng | Kiểm tra |
|---|---|
| Không vào được `http://hearth-ha:8123` | Tailscale trên máy đó đang bật? `ping hearth-ha`? Trên VM: `sudo docker ps` thấy homeassistant? Chạy lệnh iptables ở phần 4 |
| HA báo "Unauthorized" trên tablet | Tạo lại long-lived token, dán lại |
| Thiết bị Tuya mới không hiện | Tích hợp Tuya → ⋮ → Reload, rồi Tablet → Phòng & thiết bị → Tải lại |
| Xiaomi đăng nhập xong báo lỗi trang | Sửa `homeassistant.local:8123` thành `hearth-ha:8123` trên thanh địa chỉ (phần 6) |
| Tablet không ghép được với PC | Cửa sổ **Ghép tablet** trên PC còn mở và mã còn hạn? Cùng Wi-Fi? Rule tường lửa phần 7? Mở log agent (khay → Mở file log) |
| Ghép được nhưng ra ngoài thì mất PC | Tailscale bật trên PC và tablet? Rule tường lửa có `100.64.0.0/10`? |
| Bật PC không lên | Các bước hiện khi bấm Bật PC cho biết đường nào lỗi. Kiểm tra MAC, tích hợp Wake on LAN trong HA, Wake-on-LAN trong BIOS/card mạng, và đã tắt Fast startup |
| Tắt PC không được qua ESP | Có chương trình nào nghe UDP 49999 không (phần 11)? |
| Đổi máy PC hoặc cài lại Windows | Chứng chỉ đổi, cần ghép lại tablet (phần 8) |

Log agent: `%LOCALAPPDATA%\Hearth\agent.log`. Log HA: Settings → System → Logs, hoặc trên VM `sudo docker logs homeassistant --tail 100`.

---

## Mã bí mật nằm ở đâu

| Mã | Nằm ở | Không bao giờ nằm ở |
|---|---|---|
| Token Home Assistant | Kho khóa mã hóa trên tablet | GitHub, file xuất, chat |
| Token Blynk | Kho khóa trên tablet, và trong sketch ESP trên máy bạn | GitHub, file xuất, chat |
| Token ghép tablet ↔ PC | Tablet (kho khóa). PC chỉ giữ mã băm SHA-256 | GitHub, chat |
| Chứng chỉ agent | `%LOCALAPPDATA%\Hearth`, khóa bằng DPAPI | GitHub |
| Mật khẩu Wi-Fi, OTA của ESP | Sketch trên máy bạn | Repo, tài liệu, chat |
