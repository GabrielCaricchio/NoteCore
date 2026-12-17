@echo off
setlocal EnableExtensions EnableDelayedExpansion
title NoteCore - Inicializador

echo ============================================================
echo           NoteCore - Inicializacao Automatica
echo ============================================================
echo.

set "SCRIPT_DIR=%~dp0"
set "BACKEND_DIR=%SCRIPT_DIR%back-end"
set "FRONTEND_DIR=%SCRIPT_DIR%front-end"
set "STATIC_DIR=%BACKEND_DIR%\src\main\resources\static"
set "APP_URL=http://localhost:8080"
set "SERVER_WINDOW_TITLE=NoteCore Server"

:: Reutiliza somente uma instancia que responde com a interface e a API atuais
call :CHECK_CURRENT_NOTECORE
if not errorlevel 1 goto SERVER_ALREADY_RUNNING

:: Nao confunde outro processo na porta 8080 com o NoteCore
call :CHECK_PORT_8080
if not errorlevel 1 goto PORT_CONFLICT

:: Requisitos locais: JDK 21+ e o Maven Wrapper do back-end
if not exist "%BACKEND_DIR%\mvnw.cmd" goto WRAPPER_MISSING

powershell -NoProfile -Command "try { if ($env:JAVA_HOME) { $java = Join-Path $env:JAVA_HOME 'bin\java.exe'; $javac = Join-Path $env:JAVA_HOME 'bin\javac.exe' } else { $java = (Get-Command java -ErrorAction Stop).Source; $javac = (Get-Command javac -ErrorAction Stop).Source }; if (-not (Test-Path -LiteralPath $java) -or -not (Test-Path -LiteralPath $javac)) { throw 'java.exe ou javac.exe nao encontrado.' }; $javaLine = (& $java -version 2>&1 | Select-Object -First 1).ToString(); $javacLine = (& $javac -version 2>&1 | Select-Object -First 1).ToString(); if ($javaLine -match 'version\s+\D*(\d+)') { $javaMajor = [int]$Matches[1] } else { throw 'Nao foi possivel identificar a versao do Java.' }; if ($javacLine -match 'javac\s+(\d+)') { $javacMajor = [int]$Matches[1] } else { throw 'Nao foi possivel identificar a versao do javac.' }; if ($javaMajor -lt 21 -or $javacMajor -lt 21) { Write-Output ('JDK 21+ necessario. java=' + $javaMajor + ', javac=' + $javacMajor); exit 1 }; if ($javaMajor -ne $javacMajor) { Write-Output ('java e javac usam versoes diferentes: ' + $javaMajor + ' e ' + $javacMajor); exit 1 }; Write-Output ('JDK validado: java=' + $javaMajor + ', javac=' + $javacMajor); exit 0 } catch { Write-Output ('Erro ao validar JDK: ' + $_.Exception.Message); exit 1 }"
if errorlevel 1 goto JAVA_VERSION_ERROR

:: Mantem H2 como padrao, mas respeita um perfil configurado explicitamente
if not defined SPRING_PROFILES_ACTIVE set "SPRING_PROFILES_ACTIVE=default"
if /i "!SPRING_PROFILES_ACTIVE!"=="default" (
    echo Perfil Spring: default. O banco H2 persistente sera usado se nao houver URL externa configurada.
) else (
    echo Perfil Spring configurado: !SPRING_PROFILES_ACTIVE!
)
echo.

:: O Dockerfile usa front-end como fonte; sincroniza os recursos servidos pelo Maven
echo [1/3] Sincronizando a interface atual do NoteCore...
robocopy "%FRONTEND_DIR%" "%STATIC_DIR%" /E /R:2 /W:1 /NFL /NDL /NJH /NJS /NP
if errorlevel 8 goto STATIC_SYNC_FAILED

echo [2/3] Iniciando o back-end Spring Boot com Maven Wrapper...
echo       A janela "%SERVER_WINDOW_TITLE%" exibira os logs do servidor.
start "%SERVER_WINDOW_TITLE%" /D "%BACKEND_DIR%" cmd /k "title %SERVER_WINDOW_TITLE%&& set PORT=8080&& set SERVER_PORT=8080&& mvnw.cmd spring-boot:run"

echo [3/3] Aguardando a pagina atual e a rota de categorias ficarem prontas...
echo       O primeiro inicio pode levar alguns minutos para baixar dependencias.
echo.

powershell -NoProfile -Command "$deadline = (Get-Date).AddSeconds(180); do { try { $page = Invoke-WebRequest -UseBasicParsing -Uri 'http://localhost:8080/index.html' -TimeoutSec 2; if ($page.Content -match 'manageCategoriesBtn') { $api = Invoke-WebRequest -UseBasicParsing -Method Options -Uri 'http://localhost:8080/api/categories' -TimeoutSec 2; $itemApi = Invoke-WebRequest -UseBasicParsing -Method Options -Uri 'http://localhost:8080/api/categories/1' -TimeoutSec 2; $allow = [string]$api.Headers['Allow']; $itemAllow = [string]$itemApi.Headers['Allow']; if ($api.StatusCode -ge 200 -and $api.StatusCode -lt 300 -and $itemApi.StatusCode -ge 200 -and $itemApi.StatusCode -lt 300 -and $allow -match 'GET' -and $allow -match 'POST' -and $itemAllow -match 'PUT' -and $itemAllow -match 'DELETE') { exit 0 } } } catch { }; Start-Sleep -Seconds 1 } while ((Get-Date) -lt $deadline); exit 1" >nul 2>&1
if errorlevel 1 goto STARTUP_TIMEOUT

:SERVER_READY
echo.
echo ============================================================
echo   [SUCESSO] NoteCore atual pronto em http://localhost:8080
echo ============================================================
echo.
start "" "%APP_URL%"
echo Mantenha a janela "%SERVER_WINDOW_TITLE%" aberta durante o uso.
echo Para encerrar, execute parar-notecore.bat.
echo.
ping 127.0.0.1 -n 4 >nul
exit /b 0

:SERVER_ALREADY_RUNNING
echo [INFO] O NoteCore ja esta respondendo na porta 8080.
start "" "%APP_URL%"
exit /b 0

:PORT_CONFLICT
echo.
echo [ERRO] A porta 8080 esta ocupada, mas nao corresponde a interface e API atuais do NoteCore.
echo O processo nao sera encerrado automaticamente.
echo Se for uma janela "%SERVER_WINDOW_TITLE%", execute parar-notecore.bat e tente novamente.
echo Se for outro programa, feche-o manualmente antes de iniciar o NoteCore.
echo.
pause
exit /b 1

:WRAPPER_MISSING
echo [ERRO] Maven Wrapper nao encontrado em "%BACKEND_DIR%\mvnw.cmd".
pause
exit /b 1

:JAVA_VERSION_ERROR
echo [ERRO] Nao foi possivel validar um JDK 21 ou superior.
echo Confira a mensagem acima e ajuste JAVA_HOME ou o PATH para usar um JDK completo.
pause
exit /b 1

:STATIC_SYNC_FAILED
echo [ERRO] Nao foi possivel sincronizar front-end com os recursos do Spring.
echo Verifique as permissoes em "%STATIC_DIR%".
pause
exit /b 1

:STARTUP_TIMEOUT
echo.
echo [ERRO] O NoteCore nao confirmou a interface e a API de categorias em 180 segundos.
echo Consulte a janela "%SERVER_WINDOW_TITLE%" para ver erros do Maven, do banco ou do Spring.
echo Nenhum arquivo de banco foi removido ou substituido.
pause
exit /b 1

:CHECK_CURRENT_NOTECORE
powershell -NoProfile -Command "try { $page = Invoke-WebRequest -UseBasicParsing -Uri 'http://localhost:8080/index.html' -TimeoutSec 3; if ($page.Content -notmatch 'manageCategoriesBtn') { exit 1 }; $api = Invoke-WebRequest -UseBasicParsing -Method Options -Uri 'http://localhost:8080/api/categories' -TimeoutSec 3; $itemApi = Invoke-WebRequest -UseBasicParsing -Method Options -Uri 'http://localhost:8080/api/categories/1' -TimeoutSec 3; $allow = [string]$api.Headers['Allow']; $itemAllow = [string]$itemApi.Headers['Allow']; if ($api.StatusCode -ge 200 -and $api.StatusCode -lt 300 -and $itemApi.StatusCode -ge 200 -and $itemApi.StatusCode -lt 300 -and $allow -match 'GET' -and $allow -match 'POST' -and $itemAllow -match 'PUT' -and $itemAllow -match 'DELETE') { exit 0 }; exit 1 } catch { exit 1 }" >nul 2>&1
exit /b %errorlevel%

:CHECK_PORT_8080
powershell -NoProfile -Command "try { if (Get-NetTCPConnection -State Listen -LocalPort 8080 -ErrorAction Stop) { exit 0 } } catch { }; exit 1" >nul 2>&1
exit /b %errorlevel%
