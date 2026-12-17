#!/usr/bin/env bash

set -o pipefail

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"

printf '%s\n' '============================================================'
printf '%s\n' '              NoteCore - Parar com Docker'
printf '%s\n\n' '============================================================'

if ! command -v docker >/dev/null 2>&1; then
    printf '%s\n' '[ERRO] Docker nao foi encontrado no PATH.'
    exit 1
fi

if docker compose version >/dev/null 2>&1; then
    compose_command=(docker compose)
elif command -v docker-compose >/dev/null 2>&1; then
    compose_command=(docker-compose)
else
    printf '%s\n' '[ERRO] Docker Compose nao foi encontrado.'
    exit 1
fi

if ! docker info >/dev/null 2>&1; then
    printf '%s\n' '[ERRO] O servico Docker nao esta ativo ou nao esta acessivel.'
    exit 1
fi

cd "$SCRIPT_DIR" || exit 1
if ! "${compose_command[@]}" down; then
    printf '%s\n' '[ERRO] Nao foi possivel parar os servicos do NoteCore.'
    exit 1
fi

printf '\n%s\n' '[SUCESSO] Servicos do NoteCore parados e containers removidos.'
printf '%s\n' 'O volume notecore-mysql-data foi preservado.'
