#!/usr/bin/env bash
# 서버에서 실행: 새 이미지를 받아 Spring 서버만 교체하고 상태 확인에 실패하면 이전 이미지로 되돌린다.
#   SERVER_IMAGE=ghcr.io/apps-sookmyung/2026-ssok-server:abc1234 ./deploy/deploy.sh
set -Eeuo pipefail

cd "$(dirname "$0")/.."
: "${SERVER_IMAGE:?SERVER_IMAGE is required}"

STATE_FILE=.deployed-image
PREVIOUS_IMAGE=$(cat "$STATE_FILE" 2>/dev/null || true)
DEPLOYMENT_STARTED=0

wait_healthy() {
  local address
  address=$(docker compose port server 8080) || return 1
  [ -n "$address" ] || return 1
  for _ in $(seq 1 30); do
    if curl --connect-timeout 2 --max-time 3 -fsS "http://${address}/actuator/health" \
        | grep -Eq '"status"[[:space:]]*:[[:space:]]*"UP"'; then
      return 0
    fi
    sleep 3
  done
  return 1
}

rollback() {
  trap - ERR
  echo "Deployment failed" >&2
  if [ "$DEPLOYMENT_STARTED" -eq 1 ]; then
    docker compose logs --tail=100 server >&2 || true
    if [ -n "$PREVIOUS_IMAGE" ]; then
      echo "Rolling back to $PREVIOUS_IMAGE" >&2
      export SERVER_IMAGE="$PREVIOUS_IMAGE"
      if docker compose up -d --no-build --no-deps server && wait_healthy; then
        echo "Rollback succeeded" >&2
      else
        echo "Rollback failed; inspect server logs" >&2
      fi
    else
      echo "No previous image recorded; manual recovery is required" >&2
    fi
  fi
  exit 1
}
trap rollback ERR

echo "Deploying $SERVER_IMAGE"
export SERVER_IMAGE
docker compose pull server
docker compose up -d --wait --wait-timeout 120 --no-build mysql pgvector
DEPLOYMENT_STARTED=1
docker compose up -d --no-build --no-deps server

if wait_healthy; then
  printf '%s\n' "$SERVER_IMAGE" > "${STATE_FILE}.tmp"
  mv "${STATE_FILE}.tmp" "$STATE_FILE"
  trap - ERR
  docker image prune -f > /dev/null || true
  echo "Deploy succeeded"
  exit 0
fi

echo "Health check failed" >&2
rollback
