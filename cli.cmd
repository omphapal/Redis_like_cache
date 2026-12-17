@echo off
setlocal
cd /d "%~dp0"
java -Xmx96m -jar dist\omcache-cli.jar %*
exit /b %errorlevel%
