#!/bin/sh
# Deploys / starts the app (API + UI) on a Linux/macOS laptop.  Usage: ./start.sh [up|down|ps|logs|pull|load]
# Deploying a new version: set IMAGE_TAG in .env and run again. Only the API and UI containers change.
# The database is a separate stack (compose.db.yml) that this script never recreates, upgrades or
# migrates: it only creates it on the very first install and starts it if stopped. DBA: ./db.sh
. "$(dirname "$0")/common.sh"
action="${1:-up}"

tag=$(envval IMAGE_TAG "")
[ -n "$tag" ] || { echo "Set IMAGE_TAG in .env to the pushed version (e.g. IMAGE_TAG=1.0.0)." >&2; exit 1; }

case "$action" in
  down) exec docker compose down ;;   # app only; the database keeps running (./db.sh stop)
  ps)   docker compose ps; exec docker compose -f compose.db.yml ps ;;
  logs) exec docker compose logs -f --tail 100 ;;
esac

# DB_IMAGE_TAG is pinned once, then left alone: IMAGE_TAG never moves the database image.
if [ "$action" = up ]; then
  legacy_tag=$(remove_legacy_db)
  init_db_resources
  if [ -z "$(envval DB_IMAGE_TAG "")" ]; then
    pin=$legacy_tag
    if [ -z "$pin" ] && [ -n "$(db_id)" ]; then
      img=$(docker inspect -f '{{.Config.Image}}' "$(db_id)")
      case "$img" in *:db-*) pin=${img##*:db-} ;; esac
    fi
    [ -n "$pin" ] || pin=$tag
    setenvval DB_IMAGE_TAG "$pin"
    echo "Pinned DB_IMAGE_TAG=$pin in .env (changed only by the DBA from now on)."
  fi
fi
db_image="$repo:db-$(envval DB_IMAGE_TAG "$tag")"
echo "App: $repo:api/frontend-$tag   Database (untouched): $db_image"

missing_app() { for i in "$repo:api-$tag" "$repo:frontend-$tag"; do has_image "$i" || printf ' %s' "$i"; done; }

# Offline laptops: images/score-images.tar (build-images.ps1 -Export) instead of Docker Hub.
if [ "$action" = load ] || { [ "$action" = up ] && [ -f images/score-images.tar ] && [ -n "$(missing_app)" ]; }; then
  echo "Loading images from images/score-images.tar ..."
  docker load -i images/score-images.tar
fi
if [ "$action" = pull ] || { [ "$action" = up ] && [ -n "$(missing_app)" ]; }; then
  echo "Pulling api, frontend from Docker Hub ..."
  docker compose pull api frontend
fi
# The database image is fetched only for a first install (never re-pulled on a deploy).
if [ "$action" = up ] && [ -z "$(db_id)" ] && ! has_image "$db_image"; then
  echo "Pulling $db_image (first install) ..."
  docker pull "$db_image"
fi
case "$action" in
  load|pull)
    missing=$(missing_app)
    [ -z "$missing" ] || { echo "Image(s) not found:$missing" >&2; exit 1; }
    echo "App images present."; exit 0 ;;
esac

# --no-recreate: an existing db container is only started if stopped, never replaced.
echo "Database: starting if stopped (never recreated by a deploy) ..."
dbc up -d --no-recreate
wait_healthy "$(db_id)" db

if [ "$fresh_db" = 1 ]; then
  # Empty database: the API must create the tenant store and bring the schema to its version once.
  api_migrate
  docker compose up -d frontend
else
  docker compose up -d
  echo "Waiting for the API to become healthy ..."
  wait_api
fi

web=$(envval WEB_PORT 9002); api=$(envval API_PORT 8443)
echo
echo "Ready. Login: mifos / password (change it after first login)."
echo "  This laptop : http://localhost:$web/   (no certificate prompt needed)"
echo "  Do not add ?baseApiUrl=https://...:$api/ to the UI URL: it bypasses the proxy and needs the self-signed cert accepted."
ips=$( { ip -4 -o addr show scope global 2>/dev/null | awk '{sub(/\/.*/, "", $4); print $4}'; } || true)
[ -n "$ips" ] || ips=$(ifconfig 2>/dev/null | awk '/inet / && $2 != "127.0.0.1" {sub(/addr:/, "", $2); print $2}')
for ip in $ips; do
  # Skip Docker's own bridge networks.
  case "$ip" in 172.1[7-9].*|172.2[0-9].*|172.3[01].*) ;; *) echo "  LAN         : http://$ip:$web/" ;; esac
done
echo
echo "If this release has database changes, the DBA applies them: ./db.sh migrate (or ./db.sh sql <script>)."

dbbind=$(envval DB_BIND_ADDRESS 127.0.0.1); dbport=$(envval DB_PORT 3306)
echo
echo "DBeaver (MariaDB): database fineract_default, user fineract, password = DB_PASSWORD in .env"
echo "  This laptop : localhost:$dbport"
if [ "$dbbind" = 127.0.0.1 ]; then
  echo "  Other PCs   : disabled (set DB_BIND_ADDRESS=0.0.0.0 in .env and run ./db.sh up)"
else
  for ip in $ips; do
    case "$ip" in 172.1[7-9].*|172.2[0-9].*|172.3[01].*) ;; *) echo "  LAN         : $ip:$dbport" ;; esac
  done
fi
