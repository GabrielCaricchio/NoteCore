#!/usr/bin/env bash

set -o pipefail

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
SCRIPT_PATH="$SCRIPT_DIR/$(basename -- "$0")"
BACKEND_DIR="$SCRIPT_DIR/back-end"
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
            show_gui_message --info "NoteCore encerrado. Nenhum outro processo foi interrompido."
        else
            show_gui_message --error "Falha ao encerrar o NoteCore. Consulte o log: $LOG_FILE"
        fi
    fi
}

open_terminal_and_exit
trap finish EXIT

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

collect_process_tree() {
    local parent="$1"
    local child start_time

    while read -r child; do
        [[ -n "$child" ]] || continue
        collect_process_tree "$child"
    done < <(ps -axo pid=,ppid= 2>/dev/null | awk -v parent="$parent" '$2 == parent { print $1 }')
    start_time="$(process_start_time "$parent")" || return
    tree_start_times["$parent"]="$start_time"
    tree_pids="$tree_pids $parent"
}

process_start_time() {
    local pid="$1"
    local stat rest
    local -a fields

    [[ -r "/proc/$pid/stat" ]] || return 1
    IFS= read -r stat <"/proc/$pid/stat" || return 1
    rest="${stat##*) }"
    read -r -a fields <<<"$rest"
    (( ${#fields[@]} >= 20 )) || return 1
    printf '%s\n' "${fields[19]}"
}

tracked_process_is_alive() {
    local pid="$1"
    local stat rest current_start state
    local -a fields

    [[ -r "/proc/$pid/stat" ]] || return 1
    IFS= read -r stat <"/proc/$pid/stat" || return 1
    rest="${stat##*) }"
    read -r -a fields <<<"$rest"
    (( ${#fields[@]} >= 20 )) || return 1
    state="${fields[0]}"
    current_start="${fields[19]}"
    [[ "$current_start" == "${tree_start_times[$pid]:-}" && "$state" != "Z" && "$state" != "X" ]]
}

printf '%s\n' '============================================================'
printf '%s\n' '           NoteCore - Encerrar Servidor Local'
printf '%s\n\n' '============================================================'

if [[ ! -f "$PID_FILE" ]]; then
    printf '%s\n' '[INFO] Nenhum NoteCore iniciado por iniciar-notecore.sh foi localizado.'
    printf '%s\n' 'Nenhum processo na porta 8080 foi encerrado.'
    exit 0
fi

server_pid="$(cat "$PID_FILE" 2>/dev/null || true)"
if [[ ! "$server_pid" =~ ^[0-9]+$ ]]; then
    rm -f "$PID_FILE"
    printf '%s\n' '[INFO] O arquivo de processo estava invalido; nenhum processo foi encerrado.'
    exit 0
fi

if ! kill -0 "$server_pid" 2>/dev/null; then
    rm -f "$PID_FILE"
    printf '%s\n' '[INFO] O NoteCore deste projeto ja estava encerrado.'
    exit 0
fi

if ! process_is_this_notecore "$server_pid"; then
    printf '%s\n' '[ERRO] O processo registrado nao corresponde ao NoteCore deste projeto.'
    printf '%s\n' 'Nenhum processo foi encerrado; verifique o arquivo data/.notecore-server.pid.'
    exit 1
fi

tree_pids=""
declare -A tree_start_times=()
collect_process_tree "$server_pid"
for process_id in $tree_pids; do
    if tracked_process_is_alive "$process_id"; then
        kill -TERM "$process_id" 2>/dev/null || true
    fi
done

deadline=$((SECONDS + 15))
while (( SECONDS < deadline )); do
    alive=0
    for process_id in $tree_pids; do
        if tracked_process_is_alive "$process_id"; then
            alive=1
        fi
    done
    (( alive == 0 )) && break
    sleep 1
done

alive=0
for process_id in $tree_pids; do
    if tracked_process_is_alive "$process_id"; then
        alive=1
    fi
done
if (( alive != 0 )); then
    printf '%s\n' '[ERRO] O NoteCore nao encerrou em 15 segundos; nenhum processo recebeu encerramento forcado.'
    printf '%s\n' 'O arquivo PID foi mantido para permitir nova tentativa.'
    exit 1
fi

rm -f "$PID_FILE"
printf '%s\n' '[SUCESSO] Os processos do NoteCore deste projeto foram encerrados.'
