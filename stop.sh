#!/bin/sh
# Stops Unstuck, the shop and their database and messages. Deletes nothing.
cd "$(dirname "$0")" || exit 1
here=$(pwd)
for pid in $(pgrep -f 'dev\.unstuck\.'); do
  # Only programs that were started from this folder.
  [ "$(lsof -a -p "$pid" -d cwd -Fn 2>/dev/null | sed -n 's/^n//p')" = "$here" ] && kill "$pid" 2>/dev/null && echo "Stopped ($pid)"
done
docker compose stop
