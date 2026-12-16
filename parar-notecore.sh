#!/usr/bin/env bash

set -o pipefail

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
BACKEND_DIR="$SCRIPT_DIR/back-end"
PID_FILE="$SCRIPT_DIR/data/.notecore-server.pid"
tree_pids=""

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
    local child

    while read -r child; do
        [[ -n "$child" ]] || continue
        collect_process_tree "$child"
    done < <(ps -axo pid=,ppid= 2>/dev/null | awk -v parent="$parent" '$2 == parent { print $1 }')
    tree_pids="$tree_pids $parent"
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

collect_process_tree "$server_pid"
for process_id in $tree_pids; do
    kill -TERM "$process_id" 2>/dev/null || true
done

deadline=$((SECONDS + 15))
while (( SECONDS < deadline )); do
    alive=0
    for process_id in $tree_pids; do
        if kill -0 "$process_id" 2>/dev/null; then
            alive=1
        fi
    done
    (( alive == 0 )) && break
    sleep 1
done

for process_id in $tree_pids; do
    kill -KILL "$process_id" 2>/dev/null || true
done
rm -f "$PID_FILE"

printf '%s\n' '[SUCESSO] Os processos do NoteCore deste projeto foram encerrados.'
