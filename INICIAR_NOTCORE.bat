@echo off
setlocal
call "%~dp0iniciar-notecore.bat" %*
exit /b %errorlevel%
