@echo off
setlocal EnableExtensions
title NoteCore - Encerrar Servidor

echo ============================================================
echo           NoteCore - Encerrar Servidor Local
echo ============================================================
echo.

:: Localiza o app pela cadeia app -> Maven -> Maven Wrapper e pelo caminho deste projeto.
powershell -NoProfile -Command "$backend = [IO.Path]::GetFullPath((Join-Path '%~dp0' 'back-end')).TrimEnd('\'); $all = Get-CimInstance Win32_Process; $stopped = $false; foreach ($app in $all) { if ($app.Name -ne 'java.exe' -or $app.CommandLine -notmatch 'com\.noteservice\.NoteServiceApplication') { continue }; $maven = $all | Where-Object { $_.ProcessId -eq $app.ParentProcessId }; if (-not $maven -or $maven.CommandLine -notmatch 'maven\.multiModuleProjectDirectory' -or $maven.CommandLine -notmatch [regex]::Escape($backend)) { continue }; $wrapper = $all | Where-Object { $_.ProcessId -eq $maven.ParentProcessId }; if (-not $wrapper -or $wrapper.Name -ne 'cmd.exe' -or $wrapper.CommandLine -notmatch 'mvnw\.cmd spring-boot:run') { continue }; taskkill.exe /F /T /PID $wrapper.ProcessId | Out-Null; if ($LASTEXITCODE -eq 0) { $stopped = $true } }; if (-not $stopped) { exit 1 }"
if errorlevel 1 goto SERVER_NOT_FOUND

echo [SUCESSO] Os processos do NoteCore iniciado neste projeto foram encerrados.
echo.
ping 127.0.0.1 -n 3 >nul
exit /b 0

:SERVER_NOT_FOUND
echo [INFO] Nenhum NoteCore iniciado pelo Maven Wrapper deste projeto foi localizado.
echo Nenhum processo na porta 8080 foi encerrado.
echo.
ping 127.0.0.1 -n 3 >nul
exit /b 0
