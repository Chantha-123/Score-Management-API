# Shared helpers, sourced by start.sh and db.sh (same logic as common.ps1).
#   compose.yml     app: api + frontend, project <PROJECT_NAME>   (start.sh: every deploy)
#   compose.db.yml  db only, project <PROJECT_NAME>-db            (db.sh: DBA only)
set -eu
cd "$(dirname "$0")"

if [ ! -f .env ]; then
  gen() { tr -dc 'a-z0-9' </dev/urandom | head -c 24; }
  sed -e "s/^DB_ROOT_PASSWORD=\$/DB_ROOT_PASSWORD=$(gen)/" \
      -e "s/^DB_PASSWORD=\$/DB_PASSWORD=$(gen)/" .env.example > .env
  echo "Created .env with generated database passwords (keep this file)."
fi

envval() { v=$(grep "^$1=" .env | head -n1 | cut -d= -f2-); echo "${v:-$2}"; }
setenvval() {
  if grep -q "^$1=" .env; then
    tmp=$(mktemp); sed "s|^$1=.*|$1=$2|" .env > "$tmp" && cat "$tmp" > .env && rm -f "$tmp"
  else
    printf '%s=%s\n' "$1" "$2" >> .env
  fi
}

project=$(envval PROJECT_NAME score-test)
repo=$(envval IMAGE_REPO pichoudam/mini_pawnshop_v1)
db_volume="${project}_database"
db_network="${project}_dbnet"

# The database project. Never use plain `docker compose` for the db: that is the app project.
dbc() { docker compose -f compose.db.yml "$@"; }
db_id() { dbc ps -a -q db 2>/dev/null || true; }
has_image() { docker image inspect "$1" >/dev/null 2>&1; }

# External network + volume. Sets fresh_db=1 when the data volume did not exist (empty database).
fresh_db=0
init_db_resources() {
  docker network inspect "$db_network" >/dev/null 2>&1 || docker network create "$db_network" >/dev/null
  if ! docker volume inspect "$db_volume" >/dev/null 2>&1; then
    docker volume create "$db_volume" >/dev/null
    fresh_db=1
    echo "Created database volume $db_volume (new, empty database)."
  fi
}

# Before the split the db ran inside the app project: remove that container (its data volume has
# the same name and is reused). Prints the db image tag it ran, if any.
remove_legacy_db() {
  id=$(docker ps -aq --filter "label=com.docker.compose.project=$project" --filter label=com.docker.compose.service=db)
  [ -n "$id" ] || return 0
  image=$(docker inspect -f '{{.Config.Image}}' "$id")
  echo "Moving the database out of the app stack (container only; data volume $db_volume is kept) ..." >&2
  docker compose stop api >/dev/null 2>&1 || true
  docker stop -t 60 "$id" >/dev/null && docker rm "$id" >/dev/null
  case "$image" in *:db-*) echo "${image##*:db-}" ;; esac
}

wait_healthy() { # <container id> <name>
  i=0
  while :; do
    state=$(docker inspect -f '{{.State.Health.Status}}' "$1" 2>/dev/null || true)
    echo "  $2: $state"
    [ "$state" = healthy ] && return 0
    i=$((i + 1)); [ "$i" -lt 90 ] || { echo "$2 did not become healthy; check: docker logs $1" >&2; exit 1; }
    sleep 10
  done
}
wait_api() { wait_healthy "$(docker compose ps -q api)" api; }

# Starts the API once with Liquibase on (applies the changesets in its image), then restarts it
# with Liquibase off again, the normal state.
api_migrate() {
  echo "Starting the API with database migrations ON (can take several minutes) ..."
  RUN_DB_MIGRATIONS=true docker compose up -d --force-recreate api
  wait_api
  echo "Migrations applied. Restarting the API with migrations OFF ..."
  docker compose up -d --force-recreate api
  wait_api
}

db_running() {
  id=$(db_id)
  [ -n "$id" ] && [ "$(docker inspect -f '{{.State.Running}}' "$id")" = true ] || {
    echo "The database is not running: ./db.sh up" >&2; exit 1; }
}

backup_db() {
  db_running
  mkdir -p data/backups
  out="data/backups/db-$(date +%Y%m%d-%H%M%S).sql"
  echo "Backing up to $out ..."
  dbc exec -T db sh -c 'MYSQL_PWD=$MARIADB_ROOT_PASSWORD mariadb-dump -uroot --single-transaction --routines --triggers --events --databases fineract_tenants fineract_default' > "$out"
  echo "Backup done: $out. It holds real data: keep it private."
}
