#!/bin/sh
# Starts a business and Unstuck. Then open http://localhost:8200, and http://localhost:8220 (the shop: 8210) to break the business.
#   ./start.sh          the subscription business
#   ./start.sh shop     the online shop instead. Also: ./start.sh shop speed, ./start.sh shop study
#   ./start.sh speed    measure again how fast it is with up to a million orders (about 2 minutes, starts the business afresh)
#   ./start.sh study    measure again how well each way of working repairs the business (about 3 hours on a laptop, needs Ollama)
set -e
cd "$(dirname "$0")"
business=subscriptions; notebook=subscriptions; port=8220
if [ "$1" = shop ]; then business=shop; notebook=public; port=8210; shift; fi
if [ -d /opt/homebrew/opt/openjdk ] && ! java -version >/dev/null 2>&1; then
  export JAVA_HOME=/opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home PATH="/opt/homebrew/opt/openjdk/bin:$PATH"
fi
mkdir -p run
if ! nc -z localhost $port 2>/dev/null && ! nc -z localhost 8200 2>/dev/null && ! pgrep -qf "dev[.]unstuck[.]runner"; then
  mvn -q compile dependency:build-classpath -Dmdep.outputFile=target/cp.txt
fi
docker compose up -d --wait
classes="target/classes:$(cat target/cp.txt)"
wait_for() { i=0; until curl -sf -o /dev/null "$1"; do i=$((i+1)); [ $i -gt 90 ] && echo "$2 did not start, see run/" && exit 1; sleep 1; done; }
if ! nc -z localhost $port 2>/dev/null; then
  nohup java -Xmx128m -cp "$classes" dev.unstuck.runner.Runner $business > run/runner.out 2>&1 &
fi
wait_for http://localhost:$port/state "The business"
if [ "$1" = study ]; then
  exec java -Xmx256m -Dunstuck.system=$business.yml -cp "$classes" dev.unstuck.app.Study retry,rules,look,unstuck all 1 src/main/resources/static/study-$business.json
fi
if [ "$1" = speed ]; then
  exec java -Xmx256m -Dunstuck.system=$business.yml -cp "$classes" dev.unstuck.app.Speed src/main/resources/static/speed-$business.json
fi
if curl -sf http://localhost:8200/api/about | grep -qv "\"id\":\"$business\""; then echo "Unstuck is watching the other business. First run ./stop.sh"; exit 1; fi
if ! nc -z localhost 8200 2>/dev/null; then
  nohup java -Xmx256m -Dunstuck.system=$business.yml -cp "$classes" dev.unstuck.app.Unstuck --unstuck.notebook=$notebook > run/unstuck.out 2>&1 &
fi
wait_for http://localhost:8200/api/home "Unstuck"
echo "Unstuck:        http://localhost:8200"
echo "Break it:       http://localhost:$port"
curl -sf -o /dev/null http://localhost:11434/api/tags || echo "Ollama is not running, so only the rules work. Start Ollama to use the AI."
