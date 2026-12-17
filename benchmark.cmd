@echo off
setlocal
cd /d "%~dp0"
java -Xms64m -Xmx384m -jar dist\omcache-server.jar benchmark %*
exit /b %errorlevel%
