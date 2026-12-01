#!/usr/bin/env bash
# Records docs/demo/demo.gif against the running application, with the real model. Needs the
# stack up with a Gemini key: docker compose up --build --wait
set -euo pipefail
cd "$(dirname "$0")/.."

app=$(docker compose ps --quiet app)
[ -n "$app" ] || { echo 'The application is not running: docker compose up --build --wait' >&2; exit 1; }

# A recording without the model would show a part of the project that is not the point of it.
if [ "${ALLOW_NO_MODEL:-}" != 1 ] &&
	! docker inspect --format '{{json .Config.Env}}' "$app" | grep -q '"SPRING_PROFILES_ACTIVE=gemini"'; then
	echo 'The model is off: set GEMINI_API_KEY in .env and run docker compose up --wait again.' >&2
	exit 1
fi

# Shares the network of the application, so that localhost is the application there too. The key
# comes from the .env of the mounted folder or from the environment, and is never on the screen.
MSYS_NO_PATHCONV=1 docker run --rm --network "container:$app" \
	--volume "$(pwd -W 2>/dev/null || pwd):/vhs" --workdir /vhs \
	--env ORDER_INTAKE_API_KEY --env BASE=http://localhost:8080 --env DEMO_PAUSE=2 \
	--entrypoint sh ghcr.io/charmbracelet/vhs:v0.11.0 -c \
	'apt-get update -qq && apt-get install -qq -y curl >/dev/null 2>&1 && vhs docs/demo/demo.tape'
