#!/bin/sh
# Starts the shop and Unstuck. Then open http://localhost:8200, and http://localhost:8210 to break the shop.
#   ./start.sh          everything
#   ./start.sh speed    measure again how fast it is with up to a million orders (about 2 minutes, starts the shop afresh)
#   ./start.sh study    measure again how well each way of working repairs the shop (about 3 hours on a laptop, needs Ollama)
set -e
cd "$(dirname "$0")"
if [ -d /opt/homebrew/opt/openjdk ] && ! java -version >/dev/null 2>&1; then
  export JAVA_HOME=/opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home PATH="/opt/homebrew/opt/openjdk/bin:$PATH"
fi
mkdir -p run
if ! nc -z localhost 8210 2>/dev/null && ! nc -z localhost 8200 2>/dev/null; then
  mvn -q compile dependency:build-classpath -Dmdep.outputFile=target/cp.txt
fi
docker compose up -d --wait
classes="target/classes:$(cat target/cp.txt)"
wait_for() { i=0; until curl -sf -o /dev/null "$1"; do i=$((i+1)); [ $i -gt 90 ] && echo "$2 did not start, see run/" && exit 1; sleep 1; done; }
if ! nc -z localhost 8210 2>/dev/null; then
  nohup java -Xmx128m -cp "$classes" dev.unstuck.runner.Runner > run/runner.out 2>&1 &
fi
wait_for http://localhost:8210/state "The shop"
if [ "$1" = study ]; then
  exec java -Xmx256m -cp "$classes" dev.unstuck.app.Study retry,rules,look,unstuck all 1 src/main/resources/static/study.json
fi
if [ "$1" = speed ]; then
  exec java -Xmx256m -cp "$classes" dev.unstuck.app.Speed src/main/resources/static/speed.json
fi
if ! nc -z localhost 8200 2>/dev/null; then
  nohup java -Xmx256m -cp "$classes" dev.unstuck.app.Unstuck > run/unstuck.out 2>&1 &
fi
wait_for http://localhost:8200/api/home "Unstuck"
echo "Unstuck:        http://localhost:8200"
echo "Break the shop: http://localhost:8210"
curl -sf -o /dev/null http://localhost:11434/api/tags || echo "Ollama is not running, so only the rules work. Start Ollama to use the AI."
