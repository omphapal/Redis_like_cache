@echo off
setlocal
cd /d "%~dp0"
call npm --prefix studio ci --ignore-scripts || exit /b 1
call npm --prefix studio test || exit /b 1
call mvnw.cmd -B -ntp verify || exit /b 1
java scripts\Assemble.java
exit /b %errorlevel%
