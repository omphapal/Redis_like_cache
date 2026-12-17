@echo off
setlocal
cd /d "%~dp0"
java -Xms24m -Xmx192m -jar dist\omcache-server.jar start --memory 32 --clients 48 %*
exit /b %errorlevel%
