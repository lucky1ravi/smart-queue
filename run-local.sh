#!/usr/bin/env bash
# Starts the ML service (port 5000) and the Spring Boot app (port 8080) with the zero-setup H2 database.
# Needs: Java 21, Maven, Python 3.10+.    Stop with Ctrl+C.
set -e
cd "$(dirname "$0")"

if [ ! -d ml-service/.venv ]; then
  echo ">> creating Python virtualenv for the ML service"
  python3 -m venv ml-service/.venv
  ml-service/.venv/bin/pip install -q -r ml-service/requirements.txt
fi

(cd ml-service && .venv/bin/python app.py) &
ML_PID=$!
trap 'kill $ML_PID 2>/dev/null' EXIT

echo ">> starting backend on http://localhost:8080  (add --spring-boot.run.profiles=postgres for PostgreSQL)"
cd backend && mvn -q spring-boot:run "$@"
