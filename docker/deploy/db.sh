#!/bin/sh
# DBA tool for the database stack (compose.db.yml); same actions as db.ps1. App deploys
# (start.sh) never change the database. Every change takes a backup first.
#
#   ./db.sh up                  start the database, or recreate it to apply .env changes (ports)
#   ./db.sh stop                stop the database (stop the app first: ./start.sh down)
#   ./db.sh ps | logs
#   ./db.sh backup              dump fineract_tenants + fineract_default to data/backups/
#   ./db.sh migrate             backup, then apply the Liquibase changesets of api-IMAGE_TAG
#   ./db.sh sql <file> [db]     backup, then run a SQL script (default db: fineract_default)
#   ./db.sh upgrade-image <tag> backup, then move the db container to image db-<tag> (data kept)
. "$(dirname "$0")/common.sh"
action="${1:-}"

[ -n "$(envval DB_IMAGE_TAG "")" ] || { echo "DB_IMAGE_TAG is not set in .env. Run ./start.sh once (it pins it)." >&2; exit 1; }

case "$action" in
  up)
    init_db_resources
    dbc up -d
    wait_healthy "$(db_id)" db ;;
  stop) dbc stop ;;
  ps)   dbc ps ;;
  logs) exec dbc logs -f --tail 100 ;;
  backup) backup_db ;;
  migrate)
    tag=$(envval IMAGE_TAG "")
    has_image "$repo:api-$tag" || { echo "$repo:api-$tag is not on this machine; run ./start.sh pull first." >&2; exit 1; }
    backup_db
    echo "Applying the database changes shipped in api-$tag ..."
    api_migrate
    docker compose up -d frontend
    echo "Migration done." ;;
  sql)
    file="${2:-}"; db="${3:-fineract_default}"
    [ -f "$file" ] || { echo "Usage: ./db.sh sql <script.sql> [database]" >&2; exit 1; }
    case "$db" in *[!A-Za-z0-9_]*) echo "Invalid database name: $db" >&2; exit 1 ;; esac
    backup_db
    echo "Running $file on $db ..."
    # Any error stops the script (no --force); --binary-mode keeps the bytes (Khmer text) as-is.
    dbc exec -T db sh -c "MYSQL_PWD=\$MARIADB_ROOT_PASSWORD mariadb -uroot --default-character-set=utf8mb4 --binary-mode $db" < "$file"
    echo "Script applied. Restart the API if it caches what changed: docker compose restart api" ;;
  upgrade-image)
    newtag="${2:-}"
    [ -n "$newtag" ] || { echo "Usage: ./db.sh upgrade-image <tag>" >&2; exit 1; }
    has_image "$repo:db-$newtag" || docker pull "$repo:db-$newtag"
    backup_db
    # The data volume is kept; initdb scripts run only on an empty volume, so data is unchanged.
    setenvval DB_IMAGE_TAG "$newtag"
    echo "Recreating the database container on $repo:db-$newtag ..."
    dbc up -d
    wait_healthy "$(db_id)" db
    echo "Database now runs $repo:db-$newtag." ;;
  *)
    sed -n '2,11p' "$0" | sed 's/^# \{0,1\}//'; exit 1 ;;
esac
