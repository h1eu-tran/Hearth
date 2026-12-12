@echo off
rem Dong goi agent thanh 1 file ControlDeckAgent.exe (khong can cai Python tren may khac).
cd /d "%~dp0"
if not exist .venv ( py -3 -m venv .venv && .venv\Scripts\python -m pip install -r requirements.txt )
.venv\Scripts\python -m pip install pyinstaller
.venv\Scripts\pyinstaller --onefile --noconsole --name ControlDeckAgent ^
  --add-data "..\android\app\src\main\assets\www;www" agent.py
copy /y config.example.json dist\config.example.json
echo Xong: dist\ControlDeckAgent.exe  (dat config.json canh file exe)
pause
