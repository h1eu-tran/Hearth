'use strict';
/*
 * Control Deck – giao diện chính (chạy trong WebView của app Android, hoặc trong trình duyệt để thử).
 * Ba "backend": PC agent (WebSocket LAN), Home Assistant (WebSocket API), Blynk (HTTPS API).
 * Ngoài ra có loại "http" để gọi một URL bất kỳ.
 */

const STORE_KEY = 'controlDeck.config.v1';
const DEMO = /[?&]demo(=1|=true)?(&|$)/.test(location.search);

const DEFAULT_CONFIG = {
  version: 1,
  settings: { columns: 6, rows: 3, haptics: true },
  connections: {
    pc: { url: 'ws://192.168.1.10:8765/ws', token: '' },
    ha: { url: 'http://192.168.1.20:8123', token: '' },
    blynk: { server: 'blynk.cloud', token: '', pollSeconds: 5 }
  },
  pages: [
    {
      name: 'PC',
      items: [
        { type: 'pc', label: 'Bài trước', icon: '⏮', action: 'media', key: 'prev' },
        { type: 'pc', label: 'Phát/Dừng', icon: '⏯', action: 'media', key: 'playpause' },
        { type: 'pc', label: 'Bài sau', icon: '⏭', action: 'media', key: 'next' },
        { type: 'pc', label: 'Tắt tiếng', icon: '🔇', action: 'volume', key: 'mute' },
        { type: 'slider', label: 'Âm lượng', icon: '🔊', backend: 'pc_volume', span: 2 },
        { type: 'stat', label: 'CPU', metric: 'cpu' },
        { type: 'stat', label: 'RAM', metric: 'ram' },
        { type: 'stat', label: 'GPU', metric: 'gpu' },
        { type: 'stat', label: 'Mạng ↓', metric: 'net_down' },
        { type: 'pc', label: 'Chụp màn hình', icon: '📸', action: 'hotkey', keys: 'win+shift+s' },
        { type: 'pc', label: 'Task Manager', icon: '📊', action: 'hotkey', keys: 'ctrl+shift+esc' },
        { type: 'pc', label: 'Tắt mic Discord', icon: '🎙', action: 'hotkey', keys: 'ctrl+shift+m' },
        { type: 'pc', label: 'Màn hình nền', icon: '🗔', action: 'hotkey', keys: 'win+d' },
        { type: 'pc', label: 'Chrome', icon: '🌐', action: 'run', name: 'chrome' },
        { type: 'pc', label: 'Khóa máy', icon: '🔒', action: 'power', key: 'lock' },
        { type: 'pc', label: 'Tắt màn hình', icon: '🌙', action: 'power', key: 'monitor_off' },
        { type: 'pc', label: 'Tắt máy', icon: '⏻', action: 'power', key: 'shutdown', confirm: true, color: '#3a2228' }
      ]
    },
    {
      name: 'Nhà',
      items: [
        { type: 'blynk', label: 'Bật PC (WOL)', icon: '🖥', pin: 'v1', value: '1', pulse: 1000, pulseOff: '0', statusPin: 'v0', statusOn: '1' },
        { type: 'blynk', label: 'Tắt PC', icon: '⏻', pin: 'v2', value: '1', pulse: 1000, pulseOff: '0', confirm: true },
        { type: 'ha', label: 'Đèn phòng', icon: '💡', service: 'switch.toggle', entity: 'switch.den_phong' },
        { type: 'ha', label: 'Máy lạnh 26°', icon: '❄️', service: 'scene.turn_on', entity: 'scene.may_lanh_26' },
        { type: 'ha', label: 'Tắt máy lạnh', icon: '🧊', service: 'scene.turn_on', entity: 'scene.tat_may_lanh' },
        { type: 'clock', span: 1 },
        { type: 'ha', label: 'Quạt', icon: '🌀', service: 'fan.toggle', entity: 'fan.quat' },
        { type: 'slider', label: 'Tốc độ quạt', icon: '🌀', backend: 'ha', service: 'fan.set_percentage', entity: 'fan.quat', field: 'percentage', stateAttr: 'percentage', min: 0, max: 100, step: 10, span: 2 },
        { type: 'ha', label: 'Lọc không khí', icon: '🍃', service: 'fan.toggle', entity: 'fan.may_loc_khong_khi' },
        { type: 'stat', label: 'PM2.5', source: 'ha', entity: 'sensor.may_loc_pm25', unit: 'µg/m³', max: 150 },
        { type: 'stat', label: 'Nhiệt độ phòng', source: 'ha', entity: 'sensor.nhiet_do_phong', unit: '°C', max: 40 }
      ]
    },
    {
      name: 'Macro',
      items: [
        { type: 'multi', label: 'Chơi game', icon: '🎮', steps: [
          { type: 'ha', service: 'scene.turn_on', entity: 'scene.may_lanh_26' },
          { type: 'pc', action: 'run', name: 'steam' }
        ] },
        { type: 'multi', label: 'Đi ngủ', icon: '😴', confirm: true, steps: [
          { type: 'ha', service: 'switch.turn_off', entity: 'switch.den_phong' },
          { delay: 500 },
          { type: 'pc', action: 'power', key: 'shutdown' }
        ] },
        { type: 'page', label: 'Về trang PC', icon: '↩️', page: 'PC' }
      ]
    }
  ]
};

/* Mẫu cho từng loại ô, dùng khi thêm ô hoặc đổi loại trong trình sửa. */
const TEMPLATES = {
  pc_hotkey: { title: 'PC: phím tắt', item: { type: 'pc', label: 'Phím tắt', icon: '⌨️', action: 'hotkey', keys: 'ctrl+shift+m' } },
  pc_media: { title: 'PC: media', item: { type: 'pc', label: 'Phát/Dừng', icon: '⏯', action: 'media', key: 'playpause' } },
  pc_volume: { title: 'PC: âm lượng (nút)', item: { type: 'pc', label: 'Tăng âm', icon: '🔉', action: 'volume', key: 'up' } },
  pc_run: { title: 'PC: mở app/URL (định nghĩa trong agent)', item: { type: 'pc', label: 'Mở app', icon: '🚀', action: 'run', name: 'chrome' } },
  pc_text: { title: 'PC: gõ đoạn chữ', item: { type: 'pc', label: 'Gõ chữ', icon: '📝', action: 'text', text: 'Xin chào' } },
  pc_power: { title: 'PC: khóa/ngủ/tắt', item: { type: 'pc', label: 'Khóa máy', icon: '🔒', action: 'power', key: 'lock' } },
  stat_pc: { title: 'Thông số PC', item: { type: 'stat', label: 'CPU', metric: 'cpu' } },
  slider_pc: { title: 'Thanh âm lượng PC', item: { type: 'slider', label: 'Âm lượng', icon: '🔊', backend: 'pc_volume', span: 2 } },
  ha_toggle: { title: 'Home Assistant: bật/tắt', item: { type: 'ha', label: 'Đèn', icon: '💡', service: 'switch.toggle', entity: 'switch.ten_thiet_bi' } },
  ha_scene: { title: 'Home Assistant: scene', item: { type: 'ha', label: 'Scene', icon: '🎬', service: 'scene.turn_on', entity: 'scene.ten_scene' } },
  ha_slider: { title: 'Home Assistant: thanh trượt', item: { type: 'slider', label: 'Độ sáng', icon: '💡', backend: 'ha', service: 'light.turn_on', entity: 'light.ten_den', field: 'brightness_pct', stateAttr: 'brightness', stateScale: 0.3922, min: 0, max: 100, step: 5, span: 2 } },
  ha_climate: { title: 'Home Assistant: đặt nhiệt độ', item: { type: 'slider', label: 'Máy lạnh', icon: '❄️', backend: 'ha', service: 'climate.set_temperature', entity: 'climate.may_lanh', field: 'temperature', stateAttr: 'temperature', min: 16, max: 30, step: 1, span: 2 } },
  stat_ha: { title: 'Home Assistant: cảm biến', item: { type: 'stat', label: 'Nhiệt độ', source: 'ha', entity: 'sensor.ten_cam_bien', unit: '°C', max: 40 } },
  blynk: { title: 'Blynk: ghi virtual pin', item: { type: 'blynk', label: 'Blynk', icon: '📟', pin: 'v1', value: '1', pulse: 0, statusPin: '' } },
  http: { title: 'Gọi URL (HTTP)', item: { type: 'http', label: 'Webhook', icon: '🔗', method: 'POST', url: 'http://192.168.1.50/api', headers: {}, body: '' } },
  multi: { title: 'Macro nhiều bước', item: { type: 'multi', label: 'Macro', icon: '⚡', steps: [{ type: 'pc', action: 'hotkey', keys: 'win+d' }, { delay: 300 }, { type: 'pc', action: 'media', key: 'playpause' }] } },
  page: { title: 'Chuyển trang', item: { type: 'page', label: 'Trang 2', icon: '➡️', page: 2 } },
  clock: { title: 'Đồng hồ', item: { type: 'clock' } }
};

const COMMON_FIELDS = ['type', 'label', 'icon', 'color', 'span', 'rowSpan', 'confirm'];

const TYPE_HINTS = {
  pc: 'action: <code>hotkey</code> (keys: "ctrl+shift+m", nhiều tổ hợp cách nhau dấu phẩy), <code>media</code> (key: playpause/next/prev/stop), <code>volume</code> (key: up/down/mute, hoặc key:"set" + value), <code>run</code> (name: tên action trong config của agent), <code>text</code> (text), <code>power</code> (key: lock/sleep/monitor_off/shutdown/restart/logoff).',
  ha: 'service: "domain.service" (vd. <code>switch.toggle</code>, <code>light.turn_on</code>, <code>scene.turn_on</code>, <code>climate.set_temperature</code>). entity: entity_id. data: object tùy chọn. stateEntity: entity để hiện trạng thái nếu khác.',
  blynk: 'pin: <code>v1</code>, value: giá trị ghi. pulse: số ms rồi ghi lại pulseOff (dạng nút nhấn nhả, hợp cho WOL). toggle: true để đảo theo statusPin. statusPin + statusOn: pin trạng thái để tô sáng ô.',
  http: 'method, url, headers (object), body (chuỗi). Trên tablet request đi qua lớp native nên không bị CORS.',
  stat: 'PC: metric = cpu, ram, gpu, gpu_temp, vram, disk, net_down, net_up. Home Assistant: source:"ha", entity, unit, max (để vẽ thanh).',
  slider: 'backend: <code>pc_volume</code>, hoặc <code>ha</code> với service, entity, field (tên tham số), stateAttr (thuộc tính đọc trạng thái), stateScale, min, max, step.',
  multi: 'steps: danh sách bước, mỗi bước giống một ô (type pc/ha/blynk/http/page) hoặc { "delay": ms }.',
  page: 'page: tên trang hoặc số thứ tự (bắt đầu từ 1).',
  clock: 'Đồng hồ, không có tham số.'
};

/* ---------------- tiện ích ---------------- */
const $ = (s, el = document) => el.querySelector(s);
function h(tag, attrs, ...children) {
  const el = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs || {})) {
    if (v == null || v === false) continue;
    if (k === 'class') el.className = v;
    else if (k === 'style' && typeof v === 'object') Object.assign(el.style, v);
    else if (k.startsWith('on') && typeof v === 'function') el.addEventListener(k.slice(2), v);
    else if (k === 'html') el.innerHTML = v;
    else el.setAttribute(k, v === true ? '' : v);
  }
  for (const c of children.flat()) {
    if (c == null || c === false) continue;
    el.appendChild(typeof c === 'string' || typeof c === 'number' ? document.createTextNode(String(c)) : c);
  }
  return el;
}
const clone = (o) => JSON.parse(JSON.stringify(o));
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const hasNative = () => typeof window.Android !== 'undefined' && window.Android !== null;

let toastTimer;
function toast(msg, kind) {
  const t = $('#toast');
  t.textContent = msg;
  t.className = kind === 'err' ? 'err' : '';
  t.hidden = false;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { t.hidden = true; }, 2600);
}
function vibrate(ms) {
  if (!cfg.settings.haptics) return;
  try {
    if (hasNative() && Android.vibrate) Android.vibrate(ms);
    else if (navigator.vibrate) navigator.vibrate(ms);
  } catch (e) { /* bỏ qua */ }
}
function copyText(text) {
  if (hasNative() && Android.copy) { Android.copy(text); return Promise.resolve(); }
  if (navigator.clipboard) return navigator.clipboard.writeText(text);
  return Promise.reject(new Error('không copy được'));
}
function fmtBytesPerSec(b) {
  if (b == null) return '–';
  if (b >= 1048576) return (b / 1048576).toFixed(1) + ' MB/s';
  if (b >= 1024) return (b / 1024).toFixed(0) + ' KB/s';
  return Math.round(b) + ' B/s';
}

/* ---------------- HTTP qua lớp native (không bị CORS) ---------------- */
const httpPending = new Map();
let httpSeq = 0;
window.__nativeHttpCb = (id, status, body) => {
  const cb = httpPending.get(id);
  if (cb) { httpPending.delete(id); cb(status, body); }
};
function httpRequest(method, url, headers, body, timeoutMs = 8000) {
  headers = headers || {};
  if (hasNative() && Android.http) {
    return new Promise((resolve, reject) => {
      const id = 'r' + (++httpSeq);
      const timer = setTimeout(() => { httpPending.delete(id); reject(new Error('hết thời gian chờ')); }, timeoutMs + 2000);
      httpPending.set(id, (status, respBody) => {
        clearTimeout(timer);
        if (status <= 0) reject(new Error(respBody || 'lỗi mạng'));
        else resolve({ status, body: respBody });
      });
      Android.http(id, method, url, JSON.stringify(headers), body == null ? '' : String(body), timeoutMs);
    });
  }
  const ctrl = new AbortController();
  const t = setTimeout(() => ctrl.abort(), timeoutMs);
  return fetch(url, { method, headers, body: body == null || body === '' ? undefined : body, signal: ctrl.signal })
    .then(async (r) => ({ status: r.status, body: await r.text() }))
    .finally(() => clearTimeout(t));
}

/* ---------------- trạng thái kết nối ---------------- */
const statusMap = { pc: 'off', ha: 'off', blynk: 'off' };
const STATUS_LABEL = { pc: 'PC', ha: 'HA', blynk: 'Blynk' };
function setStatus(key, state) {
  statusMap[key] = state;
  renderStatus();
}
function renderStatus() {
  const el = $('#status');
  el.innerHTML = '';
  const c = cfg.connections;
  const configured = DEMO ? { pc: true, ha: true, blynk: true } : { pc: !!c.pc.url, ha: !!(c.ha.url && c.ha.token), blynk: !!c.blynk.token };
  for (const k of ['pc', 'ha', 'blynk']) {
    if (!configured[k]) continue;
    el.appendChild(h('span', { class: 'dot ' + statusMap[k], title: STATUS_LABEL[k] + ': ' + statusMap[k] }, STATUS_LABEL[k]));
  }
}

/* ---------------- PC agent ---------------- */
class PcClient {
  constructor() { this.ws = null; this.stats = {}; this.actions = []; this.retry = 1000; this.seq = 0; this.pending = new Map(); this.authed = false; }
  configure(conn) {
    this.close();
    this.conn = conn;
    this.retry = 1000;
    if (conn && conn.url) this.connect(); else setStatus('pc', 'off');
  }
  connect() {
    clearTimeout(this.timer);
    setStatus('pc', 'connecting');
    let ws;
    try { ws = new WebSocket(this.conn.url); } catch (e) { setStatus('pc', 'error'); this.schedule(); return; }
    this.ws = ws;
    this.authed = false;
    ws.onopen = () => ws.send(JSON.stringify({ type: 'auth', token: this.conn.token || '' }));
    ws.onmessage = (ev) => { let m; try { m = JSON.parse(ev.data); } catch (e) { return; } this.onMessage(m); };
    ws.onclose = () => {
      if (this.ws !== ws) return;
      this.ws = null; this.authed = false; this.stats = {};
      for (const p of this.pending.values()) p.reject(new Error('mất kết nối PC'));
      this.pending.clear();
      if (statusMap.pc !== 'error') setStatus('pc', 'off');
      refreshLive();
      this.schedule();
    };
    ws.onerror = () => {};
  }
  schedule() {
    clearTimeout(this.timer);
    this.timer = setTimeout(() => this.connect(), this.retry);
    this.retry = Math.min(this.retry * 2, 15000);
  }
  close() {
    clearTimeout(this.timer);
    if (this.ws) { const w = this.ws; this.ws = null; try { w.close(); } catch (e) { /* bỏ qua */ } }
    this.authed = false;
  }
  onMessage(m) {
    if (m.type === 'hello') {
      this.authed = true; this.retry = 1000; this.actions = m.actions || [];
      setStatus('pc', 'on');
    } else if (m.type === 'auth_failed') {
      setStatus('pc', 'error'); toast('PC: sai token', 'err'); this.retry = 30000;
    } else if (m.type === 'stats') {
      this.stats = m; refreshLive();
    } else if (m.type === 'result') {
      const p = this.pending.get(m.id);
      if (p) { this.pending.delete(m.id); if (m.ok) p.resolve(m); else p.reject(new Error(m.error || 'lỗi')); }
    }
  }
  send(cmd) {
    return new Promise((resolve, reject) => {
      if (!this.ws || this.ws.readyState !== 1 || !this.authed) { reject(new Error('PC chưa kết nối')); return; }
      const id = ++this.seq;
      this.pending.set(id, { resolve, reject });
      this.ws.send(JSON.stringify(Object.assign({}, cmd, { type: 'cmd', id })));
      setTimeout(() => { if (this.pending.has(id)) { this.pending.delete(id); reject(new Error('PC không phản hồi')); } }, 6000);
    });
  }
}

/* ---------------- Home Assistant (WebSocket API) ---------------- */
class HaClient {
  constructor() { this.ws = null; this.states = {}; this.seq = 0; this.pending = new Map(); this.retry = 1000; this.authed = false; }
  configure(conn) {
    this.close();
    this.conn = conn;
    this.retry = 1000;
    if (conn && conn.url && conn.token) this.connect(); else setStatus('ha', 'off');
  }
  wsUrl() {
    let u = this.conn.url.trim().replace(/\/+$/, '');
    if (u.startsWith('https://')) u = 'wss://' + u.slice(8);
    else if (u.startsWith('http://')) u = 'ws://' + u.slice(7);
    else if (!u.startsWith('ws')) u = 'ws://' + u;
    return u + '/api/websocket';
  }
  connect() {
    clearTimeout(this.timer);
    setStatus('ha', 'connecting');
    let ws;
    try { ws = new WebSocket(this.wsUrl()); } catch (e) { setStatus('ha', 'error'); this.schedule(); return; }
    this.ws = ws;
    this.authed = false;
    ws.onmessage = (ev) => { let m; try { m = JSON.parse(ev.data); } catch (e) { return; } this.onMessage(m); };
    ws.onclose = () => {
      if (this.ws !== ws) return;
      this.ws = null; this.authed = false;
      for (const p of this.pending.values()) p.reject(new Error('mất kết nối Home Assistant'));
      this.pending.clear();
      if (statusMap.ha !== 'error') setStatus('ha', 'off');
      this.schedule();
    };
    ws.onerror = () => {};
  }
  schedule() {
    clearTimeout(this.timer);
    this.timer = setTimeout(() => this.connect(), this.retry);
    this.retry = Math.min(this.retry * 2, 15000);
  }
  close() {
    clearTimeout(this.timer);
    if (this.ws) { const w = this.ws; this.ws = null; try { w.close(); } catch (e) { /* bỏ qua */ } }
    this.authed = false;
  }
  raw(msg) {
    return new Promise((resolve, reject) => {
      if (!this.ws || this.ws.readyState !== 1 || !this.authed) { reject(new Error('Home Assistant chưa kết nối')); return; }
      const id = ++this.seq;
      this.pending.set(id, { resolve, reject });
      this.ws.send(JSON.stringify(Object.assign({ id }, msg)));
      setTimeout(() => { if (this.pending.has(id)) { this.pending.delete(id); reject(new Error('Home Assistant không phản hồi')); } }, 8000);
    });
  }
  onMessage(m) {
    if (m.type === 'auth_required') {
      this.ws.send(JSON.stringify({ type: 'auth', access_token: this.conn.token }));
    } else if (m.type === 'auth_ok') {
      this.authed = true; this.retry = 1000; setStatus('ha', 'on');
      this.raw({ type: 'get_states' }).then((list) => {
        this.states = {};
        for (const s of list || []) this.states[s.entity_id] = s;
        refreshLive();
      }).catch(() => {});
      this.raw({ type: 'subscribe_events', event_type: 'state_changed' }).catch(() => {});
    } else if (m.type === 'auth_invalid') {
      setStatus('ha', 'error'); toast('Home Assistant: token không hợp lệ', 'err'); this.retry = 30000;
    } else if (m.type === 'event' && m.event && m.event.event_type === 'state_changed') {
      const d = m.event.data;
      if (d.new_state) this.states[d.entity_id] = d.new_state; else delete this.states[d.entity_id];
      refreshLive();
    } else if (m.type === 'result') {
      const p = this.pending.get(m.id);
      if (p) {
        this.pending.delete(m.id);
        if (m.success) p.resolve(m.result); else p.reject(new Error((m.error && m.error.message) || 'Home Assistant báo lỗi'));
      }
    }
  }
  call(service, entity, data) {
    const [domain, svc] = String(service || '').split('.');
    if (!domain || !svc) return Promise.reject(new Error('service phải có dạng domain.service'));
    const msg = { type: 'call_service', domain, service: svc, service_data: data || {} };
    if (entity) msg.target = { entity_id: entity };
    return this.raw(msg);
  }
}

/* ---------------- Blynk (HTTPS API) ---------------- */
class BlynkClient {
  constructor() { this.values = {}; this.timer = null; this.failures = 0; }
  configure(conn) {
    this.conn = conn;
    clearInterval(this.timer);
    this.values = {};
    if (!conn || !conn.token) { setStatus('blynk', 'off'); return; }
    setStatus('blynk', 'connecting');
    const every = Math.max(2, Number(conn.pollSeconds) || 5) * 1000;
    this.poll();
    this.timer = setInterval(() => this.poll(), every);
  }
  base() { return 'https://' + (this.conn.server || 'blynk.cloud').replace(/^https?:\/\//, '').replace(/\/+$/, '') + '/external/api'; }
  async update(pin, value) {
    const url = `${this.base()}/update?token=${encodeURIComponent(this.conn.token)}&${encodeURIComponent(pin)}=${encodeURIComponent(value)}`;
    const r = await httpRequest('GET', url);
    if (r.status !== 200) throw new Error('Blynk: ' + (r.body || r.status));
    this.values[String(pin).toLowerCase()] = String(value);
    setStatus('blynk', 'on');
    refreshLive();
  }
  async get(pin) {
    const url = `${this.base()}/get?token=${encodeURIComponent(this.conn.token)}&${encodeURIComponent(pin)}`;
    const r = await httpRequest('GET', url);
    if (r.status !== 200) throw new Error('Blynk: ' + (r.body || r.status));
    let v = r.body.trim();
    if (v.startsWith('[')) { try { v = String(JSON.parse(v)[0]); } catch (e) { /* giữ nguyên */ } }
    this.values[String(pin).toLowerCase()] = v;
    return v;
  }
  async poll() {
    if (!this.conn || !this.conn.token || document.hidden) return;
    const pins = new Set();
    const collect = (it) => {
      if (!it) return;
      if (it.type === 'blynk' && it.statusPin) pins.add(String(it.statusPin).toLowerCase());
      if (it.type === 'stat' && it.source === 'blynk' && it.pin) pins.add(String(it.pin).toLowerCase());
    };
    (currentPage().items || []).forEach(collect);
    if (pins.size === 0) { if (statusMap.blynk === 'connecting') setStatus('blynk', 'on'); return; }
    try {
      for (const p of pins) await this.get(p);
      this.failures = 0;
      setStatus('blynk', 'on');
    } catch (e) {
      this.failures++;
      if (this.failures >= 2) setStatus('blynk', 'error');
    }
    refreshLive();
  }
}

/* ---------------- cấu hình ---------------- */
function loadConfig() {
  try {
    const raw = localStorage.getItem(STORE_KEY);
    if (raw) return normalizeConfig(JSON.parse(raw));
  } catch (e) { console.warn('config hỏng, dùng mặc định', e); }
  return clone(DEFAULT_CONFIG);
}
function normalizeConfig(c) {
  const d = clone(DEFAULT_CONFIG);
  const out = Object.assign({}, d, c);
  out.settings = Object.assign({}, d.settings, c.settings || {});
  out.connections = {
    pc: Object.assign({}, d.connections.pc, (c.connections || {}).pc || {}),
    ha: Object.assign({}, d.connections.ha, (c.connections || {}).ha || {}),
    blynk: Object.assign({}, d.connections.blynk, (c.connections || {}).blynk || {})
  };
  if (!Array.isArray(out.pages) || out.pages.length === 0) out.pages = d.pages;
  out.pages.forEach((p, i) => { p.name = p.name || 'Trang ' + (i + 1); p.items = Array.isArray(p.items) ? p.items : []; });
  return out;
}
function saveConfig() {
  localStorage.setItem(STORE_KEY, JSON.stringify(cfg));
}

let cfg = loadConfig();
let curPage = Math.min(Number(localStorage.getItem(STORE_KEY + '.page')) || 0, cfg.pages.length - 1);
let editMode = false;
const pc = new PcClient();
const ha = new HaClient();
const blynk = new BlynkClient();
const currentPage = () => cfg.pages[curPage] || cfg.pages[0];

function connectAll() {
  if (DEMO) { startDemo(); return; }
  pc.configure(cfg.connections.pc);
  ha.configure(cfg.connections.ha);
  blynk.configure(cfg.connections.blynk);
  renderStatus();
}

/* ---------------- chế độ demo: mở index.html?demo=1 để xem giao diện với dữ liệu giả ---------------- */
function startDemo() {
  if (window.__demoTimer) return;
  for (const k of ['pc', 'ha', 'blynk']) statusMap[k] = 'on';
  pc.authed = true;
  pc.actions = Object.keys({ chrome: 1, steam: 1, spotify: 1, explorer: 1, youtube: 1 });
  let vol = 35;
  pc.send = async (cmd) => {
    await sleep(120);
    if (cmd.action === 'volume') {
      if (cmd.key === 'set') vol = Number(cmd.value);
      else if (cmd.key === 'up') vol = Math.min(100, vol + 2);
      else if (cmd.key === 'down') vol = Math.max(0, vol - 2);
    }
    toast('Demo PC: ' + Object.entries(cmd).map(([k, v]) => k + '=' + v).join(' '));
    return { ok: true };
  };
  const seed = (it) => {
    if (!it) return;
    (it.steps || []).forEach(seed);
    const e = it.stateEntity || it.entity;
    if (!e || ha.states[e]) return;
    const domain = e.split('.')[0];
    let st = { entity_id: e, state: 'off', attributes: {} };
    if (domain === 'sensor') st = { entity_id: e, state: String(it.max ? Math.round(it.max * 0.3) : 25), attributes: { unit_of_measurement: it.unit || '' } };
    if (domain === 'fan') st = { entity_id: e, state: 'on', attributes: { percentage: 40 } };
    if (domain === 'climate') st = { entity_id: e, state: 'cool', attributes: { temperature: 26 } };
    if (domain === 'light') st = { entity_id: e, state: 'on', attributes: { brightness: 180 } };
    if (domain === 'scene') st = { entity_id: e, state: '2026-01-01T00:00:00', attributes: {} };
    ha.states[e] = st;
  };
  cfg.pages.forEach((p) => p.items.forEach(seed));
  ha.authed = true;
  ha.call = async (service, entity, data) => {
    await sleep(120);
    const s = ha.states[entity] || (ha.states[entity] = { entity_id: entity, state: 'off', attributes: {} });
    const svc = String(service).split('.')[1];
    if (svc === 'toggle') s.state = s.state === 'off' ? 'on' : 'off';
    else if (svc === 'turn_on') { if (!entity.startsWith('scene.')) s.state = 'on'; }
    else if (svc === 'turn_off') s.state = 'off';
    Object.assign(s.attributes, data || {});
    if (data && data.temperature != null) s.attributes.temperature = data.temperature;
    s.attributes = Object.assign({}, s.attributes);
    ha.states[entity] = Object.assign({}, s);
    refreshLive();
    toast('Demo HA: ' + service + ' ' + (entity || ''));
  };
  blynk.values = { v0: '1' };
  blynk.update = async (pin, value) => { await sleep(120); blynk.values[String(pin).toLowerCase()] = String(value); refreshLive(); toast('Demo Blynk: ' + pin + '=' + value); };
  blynk.poll = async () => {};
  let t = 0;
  const tick = () => {
    t++;
    const wave = (base, amp, sp) => Math.max(0, Math.min(100, base + amp * Math.sin(t / sp) + (Math.random() - 0.5) * amp * 0.4));
    pc.stats = {
      cpu: wave(28, 18, 4), ram: wave(57, 4, 9), ram_used: 9.1 * 1073741824, ram_total: 16 * 1073741824,
      gpu: wave(45, 30, 6), gpu_temp: wave(62, 6, 8), vram: wave(40, 5, 10), disk: 61,
      net_down: Math.abs(Math.sin(t / 5)) * 4.5 * 1048576, net_up: Math.abs(Math.cos(t / 7)) * 0.6 * 1048576, volume: vol
    };
    refreshLive();
  };
  tick();
  window.__demoTimer = setInterval(tick, 1000);
  renderStatus();
  setTimeout(() => toast('Đang ở chế độ demo: dữ liệu giả, lệnh không gửi đi đâu cả'), 400);
}

/* ---------------- render ---------------- */
let liveUpdaters = [];
let liveQueued = false;
function refreshLive() {
  if (liveQueued) return;
  liveQueued = true;
  requestAnimationFrame(() => {
    liveQueued = false;
    for (const fn of liveUpdaters) { try { fn(); } catch (e) { console.warn(e); } }
  });
}

function render() {
  document.body.classList.toggle('editing', editMode);
  $('#editbar').hidden = !editMode;
  renderTabs();
  renderGrid();
  renderStatus();
}
function renderTabs() {
  const tabs = $('#tabs');
  tabs.innerHTML = '';
  cfg.pages.forEach((p, i) => {
    tabs.appendChild(h('button', { class: 'tab' + (i === curPage ? ' active' : ''), onclick: () => goPage(i) }, p.name));
  });
}
function goPage(i) {
  if (i < 0 || i >= cfg.pages.length || i === curPage) return;
  curPage = i;
  localStorage.setItem(STORE_KEY + '.page', String(i));
  render();
  blynk.poll();
}
function renderGrid() {
  const grid = $('#grid');
  grid.style.setProperty('--cols', cfg.settings.columns);
  document.documentElement.style.setProperty('--rows', cfg.settings.rows);
  grid.innerHTML = '';
  liveUpdaters = [];
  const items = currentPage().items;
  items.forEach((it, idx) => grid.appendChild(renderItem(it, idx)));
  if (editMode) {
    grid.appendChild(h('div', { class: 'tile add pressable', onclick: () => openEditor(-1) }, '＋'));
  }
  refreshLive();
}

function activeFromHaState(s) {
  if (!s) return null;
  return !['off', 'unavailable', 'unknown', 'closed', 'idle', 'standby', 'paused', 'not_home'].includes(s.state) && !/^\d{4}-\d{2}-\d{2}T/.test(s.state);
}

function renderItem(it, idx) {
  const span = Math.max(1, Math.min(Number(it.span) || 1, cfg.settings.columns));
  const rowSpan = Math.max(1, Number(it.rowSpan) || 1);
  const el = h('div', { class: 'tile t-' + (it.type || 'unknown'), style: { gridColumn: 'span ' + span, gridRow: 'span ' + rowSpan } });
  if (it.color) el.style.background = it.color;
  el.dataset.idx = idx;

  if (it.type === 'stat') buildStat(el, it);
  else if (it.type === 'slider') buildSlider(el, it);
  else if (it.type === 'clock') buildClock(el);
  else buildButton(el, it);

  attachPress(el, it, idx);
  return el;
}

function attachPress(el, it, idx) {
  let lpTimer = null;
  let longFired = false;
  el.addEventListener('pointerdown', (e) => {
    if (e.target.tagName === 'INPUT' && !editMode) return;
    longFired = false;
    clearTimeout(lpTimer);
    lpTimer = setTimeout(() => { longFired = true; vibrate(30); openEditor(idx); }, 650);
  });
  const cancel = () => clearTimeout(lpTimer);
  el.addEventListener('pointerup', cancel);
  el.addEventListener('pointerleave', cancel);
  el.addEventListener('pointercancel', cancel);
  el.addEventListener('click', (e) => {
    clearTimeout(lpTimer);
    if (longFired) { longFired = false; return; }
    if (editMode) { openEditor(idx); return; }
    if (e.target.tagName === 'INPUT') return;
    if (['stat', 'slider', 'clock'].includes(it.type)) return;
    runItem(it, el);
  });
}

function buildButton(el, it) {
  el.classList.add('pressable');
  el.appendChild(h('div', { class: 'icon' }, it.icon || '•'));
  el.appendChild(h('div', { class: 'label' }, it.label || ''));
  const sub = h('div', { class: 'sub' });
  el.appendChild(sub);
  if (it.type === 'ha' && (it.stateEntity || it.entity) && !String(it.service || '').startsWith('scene.')) {
    const ent = it.stateEntity || it.entity;
    liveUpdaters.push(() => {
      const s = ha.states[ent];
      const act = activeFromHaState(s);
      el.classList.toggle('active', !!act);
      el.classList.toggle('unavailable', !!s && s.state === 'unavailable');
      sub.textContent = s ? haStateText(s) : '';
    });
  } else if (it.type === 'blynk' && it.statusPin) {
    liveUpdaters.push(() => {
      const v = blynk.values[String(it.statusPin).toLowerCase()];
      const on = v != null && String(v) === String(it.statusOn != null ? it.statusOn : '1');
      el.classList.toggle('active', on);
      sub.textContent = v == null ? '' : (on ? (it.onText || 'Đang bật') : (it.offText || 'Đang tắt'));
    });
  } else if (it.type === 'pc') {
    liveUpdaters.push(() => { el.classList.toggle('unavailable', statusMap.pc !== 'on'); });
  }
}

function haStateText(s) {
  const a = s.attributes || {};
  if (s.entity_id.startsWith('climate.') && a.temperature != null) return `${s.state} · ${a.temperature}°`;
  if (s.entity_id.startsWith('fan.') && a.percentage != null && s.state === 'on') return `bật · ${a.percentage}%`;
  if (s.entity_id.startsWith('light.') && a.brightness != null && s.state === 'on') return `bật · ${Math.round(a.brightness / 2.55)}%`;
  const map = { on: 'bật', off: 'tắt', unavailable: 'mất kết nối' };
  return (map[s.state] || s.state) + (a.unit_of_measurement ? ' ' + a.unit_of_measurement : '');
}

function buildStat(el, it) {
  const val = h('div', { class: 'stat-val' }, '–');
  const extra = h('span', {}, '');
  const bar = h('i');
  el.appendChild(h('div', { class: 'stat-top' }, h('span', {}, it.label || it.metric || ''), extra));
  el.appendChild(val);
  el.appendChild(h('div', { class: 'stat-bar' }, bar));
  liveUpdaters.push(() => {
    let v = null; let pct = null; let text = '–'; let ex = '';
    if (it.source === 'ha') {
      const s = ha.states[it.entity];
      if (s) {
        const n = parseFloat(s.state);
        if (!isNaN(n)) { v = n; text = (Math.round(n * 10) / 10) + (it.unit ? ' ' + it.unit : ''); pct = it.max ? (n / it.max) * 100 : null; }
        else text = s.state;
      }
    } else if (it.source === 'blynk') {
      const raw = blynk.values[String(it.pin || '').toLowerCase()];
      if (raw != null) { const n = parseFloat(raw); text = raw + (it.unit ? ' ' + it.unit : ''); if (!isNaN(n) && it.max) pct = (n / it.max) * 100; }
    } else {
      const st = pc.stats;
      const m = it.metric || 'cpu';
      if (m === 'net_down' || m === 'net_up') {
        v = st[m]; text = fmtBytesPerSec(v); pct = v != null ? Math.min(100, (v / ((it.max || 12.5) * 1048576)) * 100) : null;
      } else if (m === 'gpu_temp') {
        v = st.gpu_temp; text = v != null ? Math.round(v) + '°C' : '–'; pct = v != null ? v : null;
      } else if (m === 'ram') {
        v = st.ram; text = v != null ? Math.round(v) + '%' : '–'; pct = v;
        if (st.ram_used != null) ex = (st.ram_used / 1073741824).toFixed(1) + '/' + (st.ram_total / 1073741824).toFixed(0) + ' GB';
      } else if (m === 'gpu') {
        v = st.gpu; text = v != null ? Math.round(v) + '%' : '–'; pct = v;
        if (st.gpu_temp != null) ex = Math.round(st.gpu_temp) + '°C';
      } else {
        v = st[m]; text = v != null ? Math.round(v) + '%' : '–'; pct = v;
      }
    }
    val.textContent = text;
    extra.textContent = ex;
    const p = pct == null || isNaN(pct) ? 0 : Math.max(0, Math.min(100, pct));
    bar.style.width = p + '%';
    bar.className = p >= 90 ? 'hot' : p >= 70 ? 'warm' : '';
  });
}

function buildSlider(el, it) {
  const min = it.min != null ? Number(it.min) : 0;
  const max = it.max != null ? Number(it.max) : 100;
  const step = it.step != null ? Number(it.step) : 1;
  const valEl = h('span', { class: 'val' }, '–');
  const input = h('input', { type: 'range', min, max, step, value: min });
  el.appendChild(h('div', { class: 'slider-top' }, h('span', {}, (it.icon ? it.icon + ' ' : '') + (it.label || '')), valEl));
  el.appendChild(input);
  let dragging = false;
  let lastSent = 0;
  let sendTimer = null;
  const send = () => {
    const v = Number(input.value);
    lastSent = Date.now();
    let p;
    if (it.backend === 'pc_volume') p = pc.send({ action: 'volume', key: 'set', value: v });
    else if (it.backend === 'ha') p = ha.call(it.service, it.entity, Object.assign({}, it.data || {}, { [it.field || 'value']: v }));
    else p = Promise.reject(new Error('slider thiếu backend'));
    p.catch((e) => toast(e.message, 'err'));
  };
  input.addEventListener('pointerdown', () => { dragging = true; });
  input.addEventListener('input', () => {
    valEl.textContent = input.value + (it.unit || (it.backend === 'pc_volume' ? '%' : ''));
    if (it.backend === 'pc_volume') { // âm lượng PC: gửi liên tục, giới hạn 8 lần/giây
      clearTimeout(sendTimer);
      if (Date.now() - lastSent > 120) send(); else sendTimer = setTimeout(send, 120);
    }
  });
  input.addEventListener('change', () => { dragging = false; clearTimeout(sendTimer); send(); vibrate(10); });
  input.addEventListener('pointerup', () => { setTimeout(() => { dragging = false; }, 300); });
  liveUpdaters.push(() => {
    if (dragging || Date.now() - lastSent < 1500) return;
    let v = null;
    if (it.backend === 'pc_volume') { v = pc.stats.volume; el.classList.toggle('unavailable', statusMap.pc !== 'on'); }
    else if (it.backend === 'ha') {
      const s = ha.states[it.entity];
      if (s) {
        const a = s.attributes || {};
        if (it.stateAttr && a[it.stateAttr] != null) v = Number(a[it.stateAttr]) * (it.stateScale || 1);
        else if (!it.stateAttr && !isNaN(parseFloat(s.state))) v = parseFloat(s.state);
        if (s.state === 'off' && it.stateAttr !== 'temperature') v = min;
        el.classList.toggle('unavailable', s.state === 'unavailable');
      }
    }
    if (v != null && !isNaN(v)) {
      input.value = Math.round(v / step) * step;
      valEl.textContent = input.value + (it.unit || (it.backend === 'pc_volume' ? '%' : ''));
    }
  });
}

function buildClock(el) {
  const t = h('div', { class: 'time' });
  const d = h('div', { class: 'date' });
  el.appendChild(t); el.appendChild(d);
  const upd = () => {
    const now = new Date();
    t.textContent = now.toLocaleTimeString('vi-VN', { hour: '2-digit', minute: '2-digit' });
    d.textContent = now.toLocaleDateString('vi-VN', { weekday: 'long', day: 'numeric', month: 'numeric' });
  };
  upd();
  liveUpdaters.push(upd);
}

/* ---------------- chạy hành động ---------------- */
async function runAction(it) {
  switch (it.type) {
    case 'pc': {
      const cmd = {};
      for (const k of ['action', 'keys', 'key', 'name', 'text', 'value']) if (it[k] != null) cmd[k] = it[k];
      await pc.send(cmd);
      break;
    }
    case 'ha':
      await ha.call(it.service, it.entity, it.data);
      break;
    case 'blynk': {
      let value = it.value != null ? it.value : '1';
      if (it.toggle && it.statusPin) {
        const cur = blynk.values[String(it.statusPin).toLowerCase()];
        const onV = it.statusOn != null ? String(it.statusOn) : '1';
        value = String(cur) === onV ? (it.offValue != null ? it.offValue : '0') : (it.onValue != null ? it.onValue : '1');
      }
      await blynk.update(it.pin, value);
      if (Number(it.pulse) > 0) {
        await sleep(Number(it.pulse));
        await blynk.update(it.pin, it.pulseOff != null ? it.pulseOff : '0');
      }
      if (it.statusPin) setTimeout(() => blynk.poll(), 3000);
      break;
    }
    case 'http': {
      const r = await httpRequest(it.method || 'GET', it.url, it.headers || {}, it.body || null);
      if (r.status < 200 || r.status >= 300) throw new Error('HTTP ' + r.status);
      break;
    }
    case 'page': {
      let i = typeof it.page === 'number' ? it.page - 1 : cfg.pages.findIndex((p) => p.name === it.page);
      if (i < 0 || i >= cfg.pages.length) throw new Error('không thấy trang ' + it.page);
      goPage(i);
      break;
    }
    case 'multi':
      for (const step of it.steps || []) {
        if (step.delay != null && !step.type) await sleep(Number(step.delay));
        else await runAction(step);
      }
      break;
    default:
      if (it.delay != null) { await sleep(Number(it.delay)); break; }
      throw new Error('loại ô không hỗ trợ: ' + it.type);
  }
}

async function runItem(it, el) {
  if (it.confirm && !(await confirmModal((it.label || 'Thực hiện') + '?'))) return;
  vibrate(15);
  el.classList.add('busy');
  try {
    await runAction(it);
    flash(el, 'flash-ok');
  } catch (e) {
    flash(el, 'flash-err');
    toast(e.message || String(e), 'err');
  } finally {
    el.classList.remove('busy');
  }
}
function flash(el, cls) {
  el.classList.add(cls);
  setTimeout(() => el.classList.remove(cls), 450);
}

/* ---------------- modal ---------------- */
let modalOnClose = null;
function openModal(content, onClose) {
  const box = $('#modalBox');
  box.innerHTML = '';
  box.appendChild(content);
  $('#modal').hidden = false;
  $('#modal').style.display = 'flex';
  modalOnClose = onClose || null;
}
function closeModal() {
  $('#modal').hidden = true;
  $('#modal').style.display = 'none';
  $('#modalBox').innerHTML = '';
  const cb = modalOnClose; modalOnClose = null;
  if (cb) cb();
}
$('#modal').addEventListener('click', (e) => { if (e.target.id === 'modal') closeModal(); });

function confirmModal(text) {
  return new Promise((resolve) => {
    let answered = false;
    const done = (v) => { if (answered) return; answered = true; closeModal(); resolve(v); };
    openModal(h('div', {},
      h('div', { class: 'confirm-text' }, text),
      h('div', { class: 'row' },
        h('span', { class: 'spacer' }),
        h('button', { class: 'btn', onclick: () => done(false) }, 'Hủy'),
        h('button', { class: 'btn primary', onclick: () => done(true) }, 'Đồng ý'))
    ), () => { if (!answered) { answered = true; resolve(false); } });
  });
}

/* ---------------- trình sửa ô ---------------- */
function templateKeyFor(it) {
  if (!it) return 'pc_hotkey';
  for (const [k, t] of Object.entries(TEMPLATES)) {
    const ti = t.item;
    if (ti.type !== it.type) continue;
    if (it.type === 'pc' && ti.action !== it.action) continue;
    if (it.type === 'slider' && ti.backend !== it.backend) continue;
    if (it.type === 'stat' && (ti.source || 'pc') !== (it.source || 'pc')) continue;
    return k;
  }
  return Object.keys(TEMPLATES).find((k) => TEMPLATES[k].item.type === it.type) || 'pc_hotkey';
}

function openEditor(idx) {
  const page = currentPage();
  const isNew = idx < 0;
  const it = isNew ? clone(TEMPLATES.pc_hotkey.item) : clone(page.items[idx]);

  const typeSel = h('select', {}, Object.entries(TEMPLATES).map(([k, t]) => h('option', { value: k }, t.title)));
  typeSel.value = templateKeyFor(it);
  const fLabel = h('input', { value: it.label || '' });
  const fIcon = h('input', { value: it.icon || '', placeholder: 'emoji hoặc chữ ngắn' });
  const fColor = h('input', { value: it.color || '', placeholder: '#1f2330 (để trống = mặc định)' });
  const fSpan = h('input', { type: 'number', min: 1, max: 6, value: it.span || 1 });
  const fRowSpan = h('input', { type: 'number', min: 1, max: 4, value: it.rowSpan || 1 });
  const fConfirm = h('input', { type: 'checkbox' });
  fConfirm.checked = !!it.confirm;
  const hint = h('div', { class: 'hint' });
  const params = h('textarea', { spellcheck: 'false' });

  const fillParams = (obj) => {
    const p = {};
    for (const [k, v] of Object.entries(obj)) if (!COMMON_FIELDS.includes(k)) p[k] = v;
    params.value = JSON.stringify(p, null, 2);
    let hintHtml = TYPE_HINTS[obj.type] || '';
    if (obj.type === 'pc' && pc.actions.length) hintHtml += '<br>Action "run" PC đang có: <code>' + pc.actions.join('</code> <code>') + '</code>';
    hint.innerHTML = hintHtml;
  };
  fillParams(it);
  typeSel.addEventListener('change', () => {
    const t = clone(TEMPLATES[typeSel.value].item);
    it.type = t.type;
    if (!fLabel.value || isNew) fLabel.value = t.label || '';
    if (!fIcon.value || isNew) fIcon.value = t.icon || '';
    if (t.span) fSpan.value = t.span;
    fillParams(t);
  });

  const collect = () => {
    let p;
    try { p = params.value.trim() ? JSON.parse(params.value) : {}; } catch (e) { toast('JSON tham số bị lỗi: ' + e.message, 'err'); return null; }
    const out = Object.assign({ type: TEMPLATES[typeSel.value].item.type }, p);
    out.type = TEMPLATES[typeSel.value].item.type;
    if (fLabel.value.trim()) out.label = fLabel.value.trim();
    if (fIcon.value.trim()) out.icon = fIcon.value.trim();
    if (fColor.value.trim()) out.color = fColor.value.trim();
    if (Number(fSpan.value) > 1) out.span = Number(fSpan.value);
    if (Number(fRowSpan.value) > 1) out.rowSpan = Number(fRowSpan.value);
    if (fConfirm.checked) out.confirm = true;
    return out;
  };
  const commit = (fn) => { fn(); saveConfig(); closeModal(); renderGrid(); };

  const actions = h('div', { class: 'row' },
    !isNew && h('button', { class: 'btn danger', onclick: async () => {
      if (await confirmModal('Xóa ô "' + (page.items[idx].label || page.items[idx].type) + '"?')) { page.items.splice(idx, 1); saveConfig(); renderGrid(); }
    } }, 'Xóa'),
    !isNew && h('button', { class: 'btn', onclick: () => commit(() => {
      if (idx > 0) { const [x] = page.items.splice(idx, 1); page.items.splice(idx - 1, 0, x); }
    }) }, '◀ Dời trái'),
    !isNew && h('button', { class: 'btn', onclick: () => commit(() => {
      if (idx < page.items.length - 1) { const [x] = page.items.splice(idx, 1); page.items.splice(idx + 1, 0, x); }
    }) }, 'Dời phải ▶'),
    !isNew && h('button', { class: 'btn', onclick: () => { const o = collect(); if (o) commit(() => page.items.splice(idx + 1, 0, o)); } }, 'Nhân bản'),
    !isNew && cfg.pages.length > 1 && h('button', { class: 'btn', onclick: () => moveToPage(idx) }, 'Chuyển trang'),
    h('span', { class: 'spacer' }),
    h('button', { class: 'btn', onclick: closeModal }, 'Đóng'),
    h('button', { class: 'btn primary', onclick: () => {
      const o = collect(); if (!o) return;
      commit(() => { if (isNew) page.items.push(o); else page.items[idx] = o; });
    } }, 'Lưu')
  );

  openModal(h('div', {},
    h('h2', {}, isNew ? 'Thêm ô' : 'Sửa ô'),
    h('div', { class: 'form' },
      h('label', {}, 'Loại'), typeSel,
      h('label', {}, 'Tên'), fLabel,
      h('label', {}, 'Icon'), fIcon,
      h('label', {}, 'Màu nền'), fColor,
      h('label', {}, 'Rộng (số cột)'), fSpan,
      h('label', {}, 'Cao (số hàng)'), fRowSpan,
      h('label', {}, 'Hỏi lại trước khi chạy'), h('div', {}, fConfirm)
    ),
    h('h3', {}, 'Tham số (JSON)'),
    hint,
    params,
    actions
  ));
}

function moveToPage(idx) {
  const page = currentPage();
  const box = h('div', {}, h('h2', {}, 'Chuyển ô sang trang'));
  cfg.pages.forEach((p, i) => {
    if (i === curPage) return;
    box.appendChild(h('button', { class: 'btn', style: { margin: '4px' }, onclick: () => {
      const [x] = page.items.splice(idx, 1); p.items.push(x); saveConfig(); closeModal(); renderGrid();
    } }, p.name));
  });
  box.appendChild(h('div', { class: 'row' }, h('span', { class: 'spacer' }), h('button', { class: 'btn', onclick: closeModal }, 'Hủy')));
  openModal(box);
}

/* ---------------- cài đặt ---------------- */
function openSettings() {
  const c = clone(cfg.connections);
  const s = clone(cfg.settings);
  const pages = cfg.pages.map((p) => ({ name: p.name, ref: p }));
  const inp = (obj, key, attrs) => {
    const el = h('input', Object.assign({ value: obj[key] != null ? obj[key] : '' }, attrs || {}));
    el.addEventListener('input', () => { obj[key] = el.type === 'number' ? Number(el.value) : el.value.trim(); });
    return el;
  };
  const haptics = h('input', { type: 'checkbox' });
  haptics.checked = !!s.haptics;
  haptics.addEventListener('change', () => { s.haptics = haptics.checked; });

  const pagesBox = h('div');
  const drawPages = () => {
    pagesBox.innerHTML = '';
    pages.forEach((p, i) => {
      const name = h('input', { value: p.name });
      name.addEventListener('input', () => { p.name = name.value; });
      pagesBox.appendChild(h('div', { class: 'pagerow' }, name,
        h('button', { class: 'btn', onclick: () => { if (i > 0) { [pages[i - 1], pages[i]] = [pages[i], pages[i - 1]]; drawPages(); } } }, '▲'),
        h('button', { class: 'btn danger', onclick: () => { if (pages.length > 1) { pages.splice(i, 1); drawPages(); } else toast('Cần ít nhất 1 trang', 'err'); } }, 'Xóa')));
    });
    pagesBox.appendChild(h('button', { class: 'btn', onclick: () => { pages.push({ name: 'Trang ' + (pages.length + 1), ref: null }); drawPages(); } }, '＋ Thêm trang'));
  };
  drawPages();

  const io = h('textarea', { spellcheck: 'false', placeholder: 'Bấm "Xuất" để lấy cấu hình hiện tại, hoặc dán cấu hình vào đây rồi bấm "Nhập".' });

  const save = () => {
    cfg.connections = c;
    cfg.settings = Object.assign(cfg.settings, s, {
      columns: Math.max(1, Math.min(12, Number(s.columns) || 6)),
      rows: Math.max(1, Math.min(8, Number(s.rows) || 3))
    });
    cfg.pages = pages.map((p) => ({ name: p.name || 'Trang', items: p.ref ? p.ref.items : [] }));
    curPage = Math.min(curPage, cfg.pages.length - 1);
    saveConfig();
    closeModal();
    connectAll();
    render();
    toast('Đã lưu');
  };

  openModal(h('div', {},
    h('h2', {}, 'Cài đặt'),
    h('h3', {}, 'PC agent'),
    h('div', { class: 'form' },
      h('label', {}, 'Địa chỉ'), inp(c.pc, 'url', { placeholder: 'ws://192.168.1.10:8765/ws' }),
      h('label', {}, 'Token'), inp(c.pc, 'token', { type: 'password', placeholder: 'token trong config.json của agent' })),
    h('h3', {}, 'Home Assistant'),
    h('div', { class: 'form' },
      h('label', {}, 'Địa chỉ'), inp(c.ha, 'url', { placeholder: 'http://192.168.1.20:8123' }),
      h('label', {}, 'Long-lived token'), inp(c.ha, 'token', { type: 'password' })),
    h('h3', {}, 'Blynk'),
    h('div', { class: 'form' },
      h('label', {}, 'Server'), inp(c.blynk, 'server', { placeholder: 'blynk.cloud hoặc sgp1.blynk.cloud' }),
      h('label', {}, 'Auth token thiết bị'), inp(c.blynk, 'token', { type: 'password' }),
      h('label', {}, 'Đọc trạng thái mỗi (giây)'), inp(c.blynk, 'pollSeconds', { type: 'number', min: 2 })),
    h('h3', {}, 'Bố cục'),
    h('div', { class: 'form' },
      h('label', {}, 'Số cột'), inp(s, 'columns', { type: 'number', min: 1, max: 12 }),
      h('label', {}, 'Số hàng'), inp(s, 'rows', { type: 'number', min: 1, max: 8 }),
      h('label', {}, 'Rung khi bấm'), h('div', {}, haptics)),
    h('h3', {}, 'Trang'),
    pagesBox,
    h('h3', {}, 'Sao lưu / khôi phục'),
    h('div', { class: 'hint' }, 'File xuất có chứa token. Chỉ lưu ở nơi riêng tư.'),
    io,
    h('div', { class: 'row' },
      h('button', { class: 'btn', onclick: () => { io.value = JSON.stringify(cfg, null, 2); copyText(io.value).then(() => toast('Đã copy cấu hình')).catch(() => {}); } }, 'Xuất'),
      h('button', { class: 'btn', onclick: () => {
        try { cfg = normalizeConfig(JSON.parse(io.value)); curPage = 0; saveConfig(); closeModal(); connectAll(); render(); toast('Đã nhập cấu hình'); }
        catch (e) { toast('JSON lỗi: ' + e.message, 'err'); }
      } }, 'Nhập'),
      h('button', { class: 'btn danger', onclick: async () => {
        if (await confirmModal('Khôi phục cấu hình mặc định? Mọi thay đổi sẽ mất.')) { cfg = clone(DEFAULT_CONFIG); curPage = 0; saveConfig(); connectAll(); render(); }
      } }, 'Mặc định'),
      h('span', { class: 'spacer' }),
      h('button', { class: 'btn', onclick: closeModal }, 'Đóng'),
      h('button', { class: 'btn primary', onclick: save }, 'Lưu'))
  ));
}

/* ---------------- vuốt đổi trang, phím back, đồng hồ ---------------- */
(function swipe() {
  let x0 = null; let y0 = null; let t0 = 0;
  const grid = $('#grid');
  grid.addEventListener('touchstart', (e) => {
    if (e.target.tagName === 'INPUT') { x0 = null; return; }
    x0 = e.touches[0].clientX; y0 = e.touches[0].clientY; t0 = Date.now();
  }, { passive: true });
  grid.addEventListener('touchend', (e) => {
    if (x0 == null) return;
    const dx = e.changedTouches[0].clientX - x0; const dy = e.changedTouches[0].clientY - y0;
    x0 = null;
    if (Date.now() - t0 < 600 && Math.abs(dx) > 120 && Math.abs(dx) > Math.abs(dy) * 2) goPage(curPage + (dx < 0 ? 1 : -1));
  }, { passive: true });
})();

window.__onBack = () => {
  if (!$('#modal').hidden) { closeModal(); return true; }
  if (editMode) { editMode = false; render(); return true; }
  return false;
};

function tickClock() {
  $('#clock').textContent = new Date().toLocaleTimeString('vi-VN', { hour: '2-digit', minute: '2-digit' });
}
setInterval(() => { tickClock(); if (currentPage().items.some((i) => i.type === 'clock')) refreshLive(); }, 15000);
tickClock();

$('#btnEdit').addEventListener('click', () => { editMode = !editMode; render(); });
$('#btnSettings').addEventListener('click', openSettings);
document.addEventListener('visibilitychange', () => { if (!document.hidden) blynk.poll(); });

/* ---------------- khởi động ---------------- */
render();
connectAll();
if (!localStorage.getItem(STORE_KEY)) {
  saveConfig();
  setTimeout(() => toast('Bấm ⚙️ để nhập địa chỉ PC, Home Assistant và Blynk'), 600);
}
