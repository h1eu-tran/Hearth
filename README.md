# Hearth – bảng điều khiển PC + nhà thông minh cho tablet

Repo này giờ chứa **Hearth**:

- `hearth-app/`: app Android native (Kotlin, Jetpack Compose) cho tablet màn ngang.
- `hearth-agent/`: agent Windows (.NET, chạy ở khay hệ thống) để tablet điều khiển PC.
- `.github/workflows/build-hearth.yml`: CI build APK, chụp màn hình và build `HearthAgent.exe`.

**Bắt đầu ở đây: [docs/SETUP.vi.md](docs/SETUP.vi.md)** – hướng dẫn từ xem thử bản demo đến cài thật (Oracle Cloud + Home Assistant + Tailscale + Tuya + Xiaomi + Blynk/ESP + agent PC + kiosk).

Phần dưới là bản cũ "Control Deck" (giao diện web + agent Python), giữ lại để tham khảo.

---

# Control Deck – tablet điều khiển PC + smarthome

App Android cho tablet (màn ngang, lưới nút tùy chỉnh kiểu Stream Deck / Flexbar / Xeneon Edge) gộp:

- **Điều khiển PC** qua một agent nhỏ chạy trên PC (mạng LAN, WebSocket): phím tắt, media, thanh âm lượng, mở app/URL, gõ chữ, khóa/tắt màn hình/ngủ/tắt máy, ô hiển thị CPU/RAM/GPU/mạng.
- **Smarthome** qua **Home Assistant** (đèn và máy lạnh Tuya, quạt và máy lọc Xiaomi) và **Blynk** (ESP: trạng thái PC, Wake-on-LAN, tắt máy).
- Ô **HTTP** để gọi webhook bất kỳ, ô **Macro** chạy nhiều bước liền nhau (vd. "Chơi game" = bật máy lạnh + mở Steam).

```
control-deck/
├── android/                     # Project Android Studio (vỏ Java + giao diện web trong assets)
│   └── app/src/main/assets/www/ # index.html, style.css, app.js  ← toàn bộ giao diện nằm ở đây
├── pc-agent/                    # Agent Python cho PC (Windows)
└── .github/workflows/build-apk.yml  # Build APK tự động nếu đẩy lên GitHub
```

---

## 0. Xem thử trên PC trước khi cài

**Chế độ demo (không cần cài gì thêm ngoài Python):** chạy `preview_demo.bat` ở thư mục gốc. Trình duyệt mở `http://localhost:8010/?demo=1`, thông số PC và trạng thái thiết bị là dữ liệu giả, bấm nút chỉ hiện thông báo, không gửi lệnh đi đâu.

**Xem đúng kích thước tablet:** trong Chrome bấm F12, rồi Ctrl+Shift+M (Device toolbar), chọn *Dimensions: Responsive* và nhập kích thước màn tablet theo chiều ngang (vd. 1280 × 800).

**Sửa giao diện:** mọi thứ nằm trong `android/app/src/main/assets/www/` (`app.js`, `style.css`, `index.html`). Sửa xong bấm F5 là thấy. Bố cục mặc định nằm ở `DEFAULT_CONFIG` đầu file `app.js`; nếu đã sửa bố cục trong app (✏️) thì bản đó lưu trong trình duyệt, muốn về mặc định dùng ⚙️ → Mặc định.

**Thử với PC thật:** chạy agent (mục 2), mở `http://localhost:8765/`, vào ⚙️ nhập `ws://localhost:8765/ws` và token trong `pc-agent/config.json`. Lúc đó các nút PC bấm thật.

## 1. Chọn kiến trúc (tóm tắt)

| Phần | Hướng | Ưu | Nhược | Chi phí |
|---|---|---|---|---|
| PC | **Agent trên PC, WebSocket LAN** (đã chọn) | Trễ vài ms, chạy không cần Internet, làm được mọi thứ (phím, âm lượng, thông số) | Phải chạy agent trên PC | 0đ |
| PC | Phần mềm có sẵn (Macro Deck, Touch Portal…) | Có sẵn | Không gộp được smarthome vào cùng app, một số bản tính phí | 0đ đến trả phí |
| Smarthome | **Home Assistant làm hub** (đề xuất) | Một API cho mọi hãng; Tuya đăng nhập bằng QR của app Smart Life, không cần tài khoản developer; Xiaomi có integration chính thức của Xiaomi; có sẵn Wake-on-LAN | Cần một máy chạy 24/7 | 0đ phần mềm, cần máy chạy 24/7 |
| Smarthome | App gọi thẳng cloud từng hãng | Không cần máy 24/7 | Tuya Cloud API cần tài khoản developer và phải xin gia hạn gói IoT Core định kỳ; Xiaomi không có API công khai cho người dùng (chỉ có hàng không chính thức) | 0đ nhưng dễ gãy |
| Blynk/ESP | **Gọi thẳng HTTPS API của Blynk** (đã làm) | Dùng ngay stack hiện có, không đổi firmware ESP | Phụ thuộc cloud Blynk | 0đ |

**Đề xuất:** agent trên PC + Home Assistant cho Tuya/Xiaomi + giữ Blynk như hiện tại. App hỗ trợ cả ba cùng lúc, nên có thể dùng PC + Blynk ngay hôm nay và thêm Home Assistant sau.

Ghi chú đã kiểm tra (12/2026):
- Integration Tuya của Home Assistant đăng nhập bằng app Smart Life/Tuya Smart (quét QR, cần *User Code* trong app), **chỉ đi qua cloud Tuya**. Scene (Tap-to-Run) tạo trong app Tuya sẽ hiện trong HA.
- Integration *Xiaomi Home* chính thức chạy qua cloud theo vùng (có server Singapore, tài khoản Việt Nam thường ở đây). Điều khiển local qua gateway trung tâm chỉ áp dụng cho vùng Trung Quốc; điều khiển LAN trực tiếp có nhưng Xiaomi khuyên không bật. Vì vậy cả Tuya lẫn Xiaomi vẫn cần Internet; phần PC thì chạy local hoàn toàn.
- Blynk: ghi `https://<server>/external/api/update?token=…&v1=1`, đọc `…/external/api/get?token=…&v0`.

---

## 2. Cài agent trên PC (Windows)

1. Cài **Python 3.10+** từ python.org (tích "Add python.exe to PATH").
2. Chép thư mục `pc-agent` lên PC, chạy **`start_agent.bat`**. Lần đầu nó tạo môi trường `.venv` và cài `aiohttp`, `psutil`, `pycaw`.
3. Lần đầu chạy, agent tạo `config.json` với **token ngẫu nhiên** và in ra địa chỉ dạng `ws://192.168.x.x:8765/ws`. Ghi lại địa chỉ và token.
4. Windows Firewall hỏi thì cho phép **Private network**.
5. Sửa phần `"actions"` trong `config.json` để thêm app hay dùng (đường dẫn exe, `steam://…`, URL, thư mục). Tablet chỉ gọi được action có tên trong file này, không chạy được lệnh tùy ý.
6. Chạy cùng Windows (ẩn cửa sổ): mở Task Scheduler → *Create Task* → Trigger *At log on* → Action: `wscript.exe` với tham số là đường dẫn tới `start_agent_hidden.vbs`. Hoặc chép shortcut của file `.vbs` vào `shell:startup`.
7. Muốn ra một file `.exe` không cần Python: chạy `build_exe.bat` → `dist\ControlDeckAgent.exe` (đặt `config.json` cạnh exe).

Thử giao diện ngay trên trình duyệt của PC: mở `http://localhost:8765/` (agent phục vụ luôn giao diện web).

Lưu ý:
- Phím tắt không tác động được vào cửa sổ đang chạy quyền Admin trừ khi agent cũng chạy quyền Admin.
- Lệnh **Ngủ** sẽ thành **Ngủ đông** nếu Hibernate đang bật (tắt bằng `powercfg /h off` nếu muốn).
- GPU: đọc qua `nvidia-smi` (card NVIDIA). Card khác thì ô GPU hiện "–".
- `"allow_power": false` để chặn tắt/khởi động lại từ tablet; `"allow_text": false` để chặn gõ chữ.
- `python agent.py --dry-run` chỉ ghi log, không bấm phím thật, để thử.

---

## 3. Home Assistant (cho Tuya và Xiaomi)

Cần một máy chạy 24/7 trong nhà (laptop cũ, mini PC, Raspberry Pi…). Cài *Home Assistant OS* hoặc Docker theo hướng dẫn trên home-assistant.io.

1. **Tuya** (đèn công tắc, máy lạnh qua cục hồng ngoại): Settings → Devices & services → Add integration → *Tuya* → nhập User Code (app Smart Life → Tôi → ⚙️ → Tài khoản và bảo mật) → quét QR bằng app.
   - Máy lạnh qua cục IR có thể không hiện thành `climate`. Cách chắc ăn: tạo **Tap-to-Run** trong Smart Life (vd. "Máy lạnh 26°", "Tắt máy lạnh"), rồi reload integration → chúng hiện thành `scene.*`, dùng ô *Home Assistant: scene*.
2. **Xiaomi** (quạt, máy lọc): cài integration *Xiaomi Home* (repo `XiaoMi/ha_xiaomi_home`, cài qua HACS hoặc chép tay), chọn server **Singapore** nếu tài khoản Mi ở Việt Nam.
3. Tạo **Long-lived access token**: bấm vào tên mình (góc dưới trái) → *Security* → *Long-lived access tokens* → Create.
4. Xem `entity_id` của từng thiết bị ở Settings → Entities, rồi sửa các ô trong app cho khớp (cấu hình mẫu dùng tên giả như `switch.den_phong`, `fan.quat`).
5. (Tùy chọn) Wake-on-LAN: HA có integration *Wake on LAN* sẵn, có thể thay cho ESP sau này.

---

## 4. Blynk (ESP hiện tại)

Trong ⚙️ của app: **Server** là địa chỉ server Blynk của bạn (vd. `blynk.cloud`, hoặc `sgp1.blynk.cloud` nếu tài khoản ở vùng Singapore; xem ở trang Blynk Console), **Auth token** là token của thiết bị ESP.

Cấu hình mẫu giả định:
- `V0` = trạng thái PC (1 = đang bật) – ô sẽ sáng viền xanh khi PC bật.
- `V1` = Wake-on-LAN (ghi 1 rồi tự ghi lại 0 sau 1 giây).
- `V2` = tắt máy.

Sửa số pin trong từng ô cho khớp firmware ESP của bạn. Nếu ESP đang dùng kiểu nút giữ trạng thái thay vì nhấn nhả, đặt `"pulse": 0`.

---

## 5. Build và cài APK

Môi trường mình dựng project không tải được Android SDK, nên APK cần build ở một trong hai cách dưới (đều miễn phí).

**Cách A – Android Studio (máy bạn):**
1. Mở thư mục `android/` bằng Android Studio, chờ Gradle sync (lần đầu tự tải SDK 35).
2. Menu *Build* → *Build App Bundle(s) / APK(s)* → *Build APK(s)*.
3. File ra ở `android/app/build/outputs/apk/debug/app-debug.apk` (hoặc `./gradlew assembleRelease` → `apk/release/app-release.apk`, đã ký bằng khóa debug để cài tay được).

**Cách B – GitHub Actions:** đẩy cả thư mục `control-deck` lên một repo GitHub riêng tư (nhánh `main`). Workflow `.github/workflows/build-apk.yml` tự build; tải APK ở tab *Actions* → lần chạy mới nhất → *Artifacts*.

**Cài lên tablet:** chép APK vào tablet, mở file, cho phép "Cài ứng dụng không rõ nguồn gốc" cho trình quản lý file. Yêu cầu Android 7.0 trở lên.

---

## 6. Dùng app

- **⚙️ Cài đặt:** nhập địa chỉ + token cho PC, Home Assistant, Blynk; số cột/hàng; đổi tên, thêm, xóa trang; xuất/nhập cấu hình JSON (file xuất có chứa token, giữ riêng tư).
- **✏️ Sửa bố cục:** chạm vào ô để sửa, ô ＋ để thêm. Cũng có thể **nhấn giữ** một ô bất kỳ để sửa nhanh. Mỗi ô có: loại, tên, icon (emoji), màu, độ rộng/cao, "hỏi lại trước khi chạy", và tham số JSON.
- **Vuốt ngang** để đổi trang. Chấm màu góc trên phải: xanh = đã kết nối, vàng = đang kết nối, đỏ = sai token/lỗi.
- App giữ màn hình luôn sáng và ẩn thanh hệ thống. Nút Back chỉ đóng hộp thoại/thoát chế độ sửa, không thoát app.

### Các loại ô (tham số JSON)

| type | Tham số |
|---|---|
| `pc` | `action`: `hotkey` (`keys`: `"ctrl+shift+m"`, nhiều tổ hợp cách bằng dấu phẩy) · `media` (`key`: playpause/next/prev/stop) · `volume` (`key`: up/down/mute, hoặc `"set"` + `value`) · `run` (`name`: action trong config agent) · `text` (`text`) · `power` (`key`: lock/monitor_off/sleep/shutdown/restart/logoff) |
| `ha` | `service` (`"switch.toggle"`, `"scene.turn_on"`…), `entity`, `data` (tùy chọn), `stateEntity` (tùy chọn) |
| `blynk` | `pin`, `value`, `pulse` (ms), `pulseOff`, `toggle`, `statusPin`, `statusOn` |
| `http` | `method`, `url`, `headers`, `body` |
| `stat` | PC: `metric` = cpu/ram/gpu/gpu_temp/vram/disk/net_down/net_up · HA: `source:"ha"`, `entity`, `unit`, `max` |
| `slider` | `backend:"pc_volume"` hoặc `backend:"ha"` + `service`, `entity`, `field`, `stateAttr`, `stateScale`, `min`, `max`, `step` |
| `multi` | `steps`: danh sách bước (mỗi bước giống một ô) hoặc `{ "delay": 500 }` |
| `page` | `page`: tên trang hoặc số thứ tự |
| `clock` | – |

Phím hỗ trợ: a–z, 0–9, f1–f24, ctrl, shift, alt, win, tab, esc, enter, space, backspace, delete, insert, home, end, pageup, pagedown, up, down, left, right, printscreen, num0–num9, phím media, và các dấu chấm phẩy, bằng, phẩy, gạch ngang, chấm, gạch chéo, dấu huyền, ngoặc vuông, gạch ngược, nháy đơn.

---

## 7. Bảo mật

- Agent chỉ nghe trong LAN, mỗi kết nối phải gửi đúng token. Đừng mở cổng 8765 ra Internet.
- Muốn điều khiển khi ra ngoài: dùng VPN về nhà (vd. Tailscale/WireGuard) thay vì mở cổng.
- Token Home Assistant/Blynk lưu trong bộ nhớ của app trên tablet. Không có token nào nằm trong mã nguồn.

## 8. Sửa giao diện

Toàn bộ giao diện là `android/app/src/main/assets/www/` (HTML/CSS/JS thuần, không cần build). Sửa xong mở `http://localhost:8765/` trên PC để xem ngay (agent phục vụ thư mục này), rồi build lại APK để đưa lên tablet.
