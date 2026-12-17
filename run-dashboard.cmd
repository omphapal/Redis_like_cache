@echo off
setlocal
cd /d "%~dp0"
java -Xms32m -Xmx384m -jar dist\omcache-server.jar start --dashboard --diagnostics %*
exit /b %errorlevel%
