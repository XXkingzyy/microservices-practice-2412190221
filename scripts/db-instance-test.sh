#!/usr/bin/env bash
# Validate the running split deployment; no data writes.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
export COMPOSE_PROJECT_NAME="${COMPOSE_PROJECT_NAME:-foodfourlab}"
export COMPOSE_FILE="${COMPOSE_FILE:-compose.yaml:compose.monitoring.yaml}"
read_db() {
    docker compose exec -T "$1" sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -h 127.0.0.1 -u"$MYSQL_USER" "$MYSQL_DATABASE" -Nse "$1"' _ "$2"
}
uuids=()
volumes=()
for key in user menu order notification; do
    case "$key" in user) db=userdb; account=user;; menu) db=menudb; account=menu;; order) db=orderdb; account=order_user;; notification) db=notificationdb; account=notification_user;; esac
    svc="mysql-$key"
    cid=$(docker compose ps -q "$svc")
    test -n "$cid"
    test "$(docker inspect -f '{{.State.Health.Status}}' "$cid")" = healthy
    IFS=$'\t' read -r uuid actual actor < <(read_db "$svc" 'SELECT @@server_uuid,DATABASE(),CURRENT_USER()')
    [[ "$actual" == "$db" && "$actor" == "$account@"* && -n "$uuid" ]]
    volume=$(docker inspect -f '{{range .Mounts}}{{if eq .Destination "/var/lib/mysql"}}{{.Name}}{{end}}{{end}}' "$cid")
    test -n "$volume"
    for other in userdb menudb orderdb notificationdb; do
        if [[ "$other" != "$db" ]] && read_db "$svc" "USE $other" >/dev/null 2>&1; then
            echo "$svc unexpectedly accessed $other" >&2; exit 1
        fi
    done
    url=$(docker compose exec -T "$key-service" printenv DB_URL)
    [[ "$url" == "jdbc:mysql://$svc:3306/$db"* ]]
    echo "$svc | $actual | $uuid | $volume"
    uuids+=("$uuid"); volumes+=("$volume")
done
[[ "$(printf '%s\n' "${uuids[@]}" | sort -u | wc -l)" == 4 ]]
[[ "$(printf '%s\n' "${volumes[@]}" | sort -u | wc -l)" == 4 ]]
echo 'PASS: four healthy servers, separate volumes and business accounts'
