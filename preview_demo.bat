@echo off
rem Xem giao dien tren PC voi du lieu gia (khong can agent, Home Assistant hay Blynk).
cd /d "%~dp0android\app\src\main\assets\www"
start "" "http://localhost:8000/?demo=1"
py -3 -m http.server 8000 || python -m http.server 8000
