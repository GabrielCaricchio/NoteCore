#!/usr/bin/env bash

set -o pipefail

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
SCRIPT_PATH="$SCRIPT_DIR/$(basename -- "$0")"
BACKEND_DIR="$SCRIPT_DIR/back-end"
FRONTEND_DIR="$SCRIPT_DIR/front-end"
STATIC_DIR="$BACKEND_DIR/src/main/resources/static"
APP_URL="http://127.0.0.1:8080"
PID_FILE="$SCRIPT_DIR/data/.notecore-server.pid"
LOG_FILE="$SCRIPT_DIR/notecore-server.log"
NO_TERMINAL=0

show_gui_message() {
    local kind="$1"
    local message="$2"

    if command -v zenity >/dev/null 2>&1; then
        zenity "$kind" --title="NoteCore" --width=480 --text="$message" >/dev/null 2>&1 || true
    elif command -v kdialog >/dev/null 2>&1; then
        if [[ "$kind" == "--error" ]]; then
            kdialog --title="NoteCore" --error "$message" >/dev/null 2>&1 || true
        else
            kdialog --title="NoteCore" --msgbox "$message" >/dev/null 2>&1 || true
        fi
    elif command -v notify-send >/dev/null 2>&1; then
        notify-send "NoteCore" "$message" >/dev/null 2>&1 || true
    elif command -v xdg-open >/dev/null 2>&1 && [[ -f "$LOG_FILE" ]]; then
        xdg-open "$LOG_FILE" >/dev/null 2>&1 || true
    fi
}

open_terminal_and_exit() {
    [[ "${NOTECORE_TERMINAL_RUNNING:-0}" == "1" ]] && return
    if [[ -t 0 || -t 1 ]]; then
        return
    fi

    if [[ -n "${DISPLAY:-}" || -n "${WAYLAND_DISPLAY:-}" ]]; then
        if command -v gnome-terminal >/dev/null 2>&1 &&
            gnome-terminal -- env NOTECORE_TERMINAL_RUNNING=1 bash "$SCRIPT_PATH"; then
            exit 0
        fi
        if command -v mate-terminal >/dev/null 2>&1 &&
            mate-terminal -- env NOTECORE_TERMINAL_RUNNING=1 bash "$SCRIPT_PATH"; then
            exit 0
        fi
        if command -v cinnamon-terminal >/dev/null 2>&1 &&
            cinnamon-terminal -- env NOTECORE_TERMINAL_RUNNING=1 bash "$SCRIPT_PATH"; then
            exit 0
        fi
        if command -v x-terminal-emulator >/dev/null 2>&1 &&
            x-terminal-emulator -e env NOTECORE_TERMINAL_RUNNING=1 bash "$SCRIPT_PATH"; then
            exit 0
        fi
        if command -v konsole >/dev/null 2>&1 &&
            konsole --hold -e env NOTECORE_TERMINAL_RUNNING=1 bash "$SCRIPT_PATH"; then
            exit 0
        fi
        if command -v xfce4-terminal >/dev/null 2>&1; then
            local quoted_script
            printf -v quoted_script '%q' "$SCRIPT_PATH"
            if xfce4-terminal --hold --command="env NOTECORE_TERMINAL_RUNNING=1 bash $quoted_script"; then
                exit 0
            fi
        fi
        if command -v xterm >/dev/null 2>&1 &&
            xterm -hold -e env NOTECORE_TERMINAL_RUNNING=1 bash "$SCRIPT_PATH"; then
            exit 0
        fi
    fi

    NO_TERMINAL=1
    if ! { exec >>"$LOG_FILE" 2>&1; }; then
        printf '[ERRO] Nao foi possivel abrir um terminal nem gravar o log em %s.\n' "$LOG_FILE" >&2
        show_gui_message --error "O NoteCore nao conseguiu abrir um terminal nem gravar o log em $LOG_FILE."
        exit 1
    fi
}

finish() {
    local status=$?

    if [[ "${NOTECORE_TERMINAL_RUNNING:-0}" == "1" && -t 0 ]]; then
        if (( status != 0 )); then
            printf '\nA execucao falhou. Consulte o log: %s\n' "$LOG_FILE"
        fi
        printf '\nPressione Enter para fechar esta janela... '
        read -r _ || true
    elif (( NO_TERMINAL == 1 )); then
        if (( status == 0 )); then
            show_gui_message --info "NoteCore iniciado em $APP_URL. Log: $LOG_FILE"
        else
            show_gui_message --error "Falha ao iniciar o NoteCore. Consulte o log: $LOG_FILE"
        fi
    fi
}

open_terminal_and_exit
trap finish EXIT

print_header() {
    printf '%s\n' '============================================================'
    printf '%s\n' '          NoteCore - Inicializacao Automatica'
    printf '%s\n\n' '============================================================'
}

allow_header_has_methods() {
    local headers="$1"
    shift
    local status allow method

    status="$(printf '%s\n' "$headers" | awk '/^HTTP\// { code = $2 } END { print code }')"
    allow="$(printf '%s\n' "$headers" | awk 'tolower($1) == "allow:" { $1 = ""; sub(/^[[:space:]]+/, ""); print }' | tr -d '\r')"
    [[ "$status" =~ ^2[0-9][0-9]$ ]] || return 1

    for method in "$@"; do
        if ! printf '%s\n' "$allow" | tr ',' '\n' | sed 's/^[[:space:]]*//;s/[[:space:]]*$//' | grep -Fxqi "$method"; then
            return 1
        fi
    done
}

is_current_notecore() {
    local page api_headers item_headers

    page="$(curl -fsS --max-time 3 "$APP_URL/index.html" 2>/dev/null)" || return 1
    [[ "$page" == *'id="loginScreen"'* ]] || return 1

    api_headers="$(curl -sS -D - -o /dev/null -X OPTIONS --max-time 3 "$APP_URL/api/notes/categories" 2>/dev/null)" || return 1
    item_headers="$(curl -sS -D - -o /dev/null -X OPTIONS --max-time 3 "$APP_URL/api/notes/1" 2>/dev/null)" || return 1
    allow_header_has_methods "$api_headers" GET || return 1
    allow_header_has_methods "$item_headers" GET PUT DELETE
}

port_8080_is_listening() {
    ( : >/dev/tcp/127.0.0.1/8080 ) 2>/dev/null
}

process_is_this_notecore() {
    local pid="$1"
    local process_command

    process_command="$(ps -p "$pid" -o args= 2>/dev/null || true)"
    case "$process_command" in
        *"$BACKEND_DIR"*)
            case "$process_command" in
                *mvnw*|*maven*|*NoteServiceApplication*) return 0 ;;
            esac
            ;;
    esac
    return 1
}

wait_for_notecore() {
    local deadline=$((SECONDS + 180))
    while (( SECONDS < deadline )); do
        is_current_notecore && return 0
        sleep 1
    done
    return 1
}

open_browser() {
    if command -v xdg-open >/dev/null 2>&1; then
        xdg-open "$APP_URL" >/dev/null 2>&1 &
    elif command -v open >/dev/null 2>&1; then
        open "$APP_URL" >/dev/null 2>&1 &
    fi
}

print_header

if ! command -v curl >/dev/null 2>&1; then
    printf '%s\n' '[ERRO] O comando curl e necessario para verificar o servidor.'
    exit 1
fi
if ! command -v nohup >/dev/null 2>&1; then
    printf '%s\n' '[ERRO] O comando nohup e necessario para manter o servidor em execucao.'
    exit 1
fi

if is_current_notecore; then
    printf '%s\n' '[INFO] O NoteCore ja responde com a interface e a API atuais.'
    open_browser
    exit 0
fi

if [[ -f "$PID_FILE" ]]; then
    existing_pid="$(cat "$PID_FILE" 2>/dev/null || true)"
    if [[ "$existing_pid" =~ ^[0-9]+$ ]] && kill -0 "$existing_pid" 2>/dev/null && process_is_this_notecore "$existing_pid"; then
        printf '%s\n' '[INFO] O NoteCore deste projeto ja esta iniciando; aguardando a interface e a API.'
        if wait_for_notecore; then
            printf '%s\n' '[SUCESSO] NoteCore pronto em http://localhost:8080.'
            open_browser
            exit 0
        fi
        printf '%s\n' '[ERRO] O NoteCore nao ficou pronto em 180 segundos.'
        printf 'Consulte os logs em %s.\n' "$LOG_FILE"
        exit 1
    fi
    rm -f "$PID_FILE"
fi

if port_8080_is_listening; then
    printf '%s\n' '[ERRO] A porta 8080 esta ocupada por outro servico.'
    printf '%s\n' 'O processo nao sera encerrado automaticamente.'
    exit 1
fi

if [[ ! -f "$BACKEND_DIR/mvnw" ]]; then
    printf '[ERRO] Maven Wrapper nao encontrado em %s.\n' "$BACKEND_DIR/mvnw"
    exit 1
fi

if [[ ! -d "$FRONTEND_DIR" ]]; then
    printf '[ERRO] Diretorio do front-end nao encontrado em %s.\n' "$FRONTEND_DIR"
    exit 1
fi

if [[ -n "${JAVA_HOME:-}" ]]; then
    java_bin="$JAVA_HOME/bin/java"
    javac_bin="$JAVA_HOME/bin/javac"
else
    java_bin="$(command -v java 2>/dev/null || true)"
    javac_bin="$(command -v javac 2>/dev/null || true)"
fi

if [[ -z "$java_bin" || -z "$javac_bin" || ! -x "$java_bin" || ! -x "$javac_bin" ]]; then
    printf '%s\n' '[ERRO] Nao foi encontrado um JDK completo. Configure JAVA_HOME ou o PATH.'
    exit 1
fi

java_major="$("$java_bin" -version 2>&1 | sed -nE 's/.*version "([0-9]+).*/\1/p' | head -n 1)"
javac_major="$("$javac_bin" -version 2>&1 | sed -nE 's/.*javac ([0-9]+).*/\1/p' | head -n 1)"
if [[ ! "$java_major" =~ ^[0-9]+$ || ! "$javac_major" =~ ^[0-9]+$ ]] || (( java_major < 21 || javac_major < 21 )); then
    printf '%s\n' '[ERRO] E necessario um JDK 21 ou superior.'
    exit 1
fi
if (( java_major != javac_major )); then
    printf '[ERRO] java e javac usam versoes diferentes: %s e %s.\n' "$java_major" "$javac_major"
    exit 1
fi
printf 'JDK validado: java=%s, javac=%s.\n' "$java_major" "$javac_major"

if [[ -z "${SPRING_PROFILES_ACTIVE:-}" ]]; then
    export SPRING_PROFILES_ACTIVE=default
fi
printf 'Perfil Spring: %s.\n\n' "$SPRING_PROFILES_ACTIVE"

printf '%s\n' '[1/3] Sincronizando a interface nos recursos do Spring...'
if ! mkdir -p "$STATIC_DIR" || ! cp -R "$FRONTEND_DIR/." "$STATIC_DIR/"; then
    printf '%s\n' '[ERRO] Nao foi possivel sincronizar os arquivos do front-end.'
    exit 1
fi

printf '%s\n' '[2/3] Iniciando o back-end com o Maven Wrapper...'
if ! mkdir -p "$(dirname -- "$PID_FILE")"; then
    printf '%s\n' '[ERRO] Nao foi possivel criar o diretorio de dados do NoteCore.'
    exit 1
fi
(
    cd "$BACKEND_DIR" || exit 1
    export PORT=8080
    export SERVER_PORT=8080
    exec nohup sh "$BACKEND_DIR/mvnw" spring-boot:run
) >>"$LOG_FILE" 2>&1 </dev/null &
server_pid=$!
if ! printf '%s\n' "$server_pid" >"$PID_FILE"; then
    printf '%s\n' '[ERRO] Nao foi possivel gravar o identificador do processo.'
    printf 'O processo iniciado foi %s; consulte %s antes de encerra-lo.\n' "$server_pid" "$LOG_FILE"
    exit 1
fi

printf '%s\n' '[3/3] Aguardando a interface e a API de notas (ate 180 segundos)...'
if ! wait_for_notecore; then
    printf '%s\n' '[ERRO] O NoteCore nao confirmou a interface e a API em 180 segundos.'
    printf 'Consulte os logs em %s.\n' "$LOG_FILE"
    exit 1
fi

printf '\n%s\n' '============================================================'
printf '%s\n' '   [SUCESSO] NoteCore pronto em http://localhost:8080'
printf '%s\n\n' '============================================================'
open_browser
printf 'Logs do servidor: %s\n' "$LOG_FILE"
printf '%s\n' 'Para encerrar, execute parar-notecore.sh.'
