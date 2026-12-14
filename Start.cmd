@echo off
setlocal
cd /d "%~dp0"
chcp 65001 >nul
if exist "python_embeded\python.exe" (
  "python_embeded\python.exe" -X utf8 run.py %*
  goto finish
)
if exist "..\python_embeded\python.exe" (
  "..\python_embeded\python.exe" -X utf8 run.py %*
  goto finish
)
if exist "..\python_embedded\python.exe" (
  "..\python_embedded\python.exe" -X utf8 run.py %*
  goto finish
)
if exist "..\.venv\Scripts\python.exe" (
  "..\.venv\Scripts\python.exe" -X utf8 run.py %*
  goto finish
)
where py >nul 2>&1
if not errorlevel 1 (
  py -3 -X utf8 run.py %*
  goto finish
)
where python >nul 2>&1
if not errorlevel 1 (
  python -X utf8 run.py %*
  goto finish
)
echo Python 3.9+ required. Place this folder next to ComfyUI's python_embeded folder.
:finish
pause
