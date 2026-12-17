@echo off
setlocal
cd /d "%~dp0"
java -Xmx64m -jar dist\omcache-server.jar stop %*
exit /b %errorlevel%
