@echo off
setlocal
cd /d "%~dp0"
call mvnw.cmd -B -ntp verify || exit /b 1
call npm --prefix studio test
exit /b %errorlevel%
