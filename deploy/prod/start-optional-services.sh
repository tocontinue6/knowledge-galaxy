#!/usr/bin/env bash
# 启动 Neo4j 与 GROBID 可选服务（Ubuntu + Docker Compose）
# 用法：bash deploy/prod/start-optional-services.sh
# 前提：
#   1. 已安装 docker 与 docker compose 插件；
#   2. 已把 deploy/prod/neo4j.env.example 复制为 deploy/neo4j/.env.neo4j 并改好密码；
#   3. 已把 deploy/prod/grobid.env.example 复制为 deploy/grobid/.env；
#   4. 服务器建议 16G 内存；4C8G 不要同时启动两个服务。
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
NEO4J_DIR="$ROOT/deploy/neo4j"
GROBID_DIR="$ROOT/deploy/grobid"

if docker compose version >/dev/null 2>&1; then
  COMPOSE="docker compose"
elif command -v docker-compose >/dev/null 2>&1; then
  COMPOSE="docker-compose"
else
  echo "未找到 docker compose 或 docker-compose，请先安装 Docker Compose 插件。" >&2
  exit 1
fi

if [[ ! -f "$NEO4J_DIR/.env.neo4j" ]]; then
  echo "缺少 $NEO4J_DIR/.env.neo4j，请先复制 deploy/prod/neo4j.env.example 并填写密码。" >&2
  exit 1
fi

echo "==> 启动 Neo4j"
$COMPOSE --env-file "$NEO4J_DIR/.env.neo4j" -f "$NEO4J_DIR/docker-compose.yml" up -d

# shellcheck disable=SC1091
set -a
source "$NEO4J_DIR/.env.neo4j"
set +a

echo "==> 等待 Neo4j 就绪（最多 180 秒）"
for i in $(seq 1 60); do
  if docker exec researchos-neo4j cypher-shell -u "${NEO4J_USER:-neo4j}" -p "$NEO4J_PASSWORD" "RETURN 1" >/dev/null 2>&1; then
    break
  fi
  if [[ "$i" -eq 60 ]]; then
    echo "Neo4j 未在预期时间内就绪，请查看：docker logs researchos-neo4j" >&2
    exit 1
  fi
  sleep 3
done

echo "==> 应用 Neo4j 约束与索引"
docker exec -i researchos-neo4j cypher-shell -u "${NEO4J_USER:-neo4j}" -p "$NEO4J_PASSWORD" -f /cypher/V001__constraints.cypher
docker exec -i researchos-neo4j cypher-shell -u "${NEO4J_USER:-neo4j}" -p "$NEO4J_PASSWORD" -f /cypher/V002__indexes.cypher

echo "==> 启动 GROBID"
if [[ -f "$GROBID_DIR/images/grobid-0.9.1-crf.tar" ]]; then
  if ! docker image inspect "grobid/grobid:0.9.1-crf" >/dev/null 2>&1; then
    echo "加载 GROBID 离线镜像（约 510MB）"
    docker load -i "$GROBID_DIR/images/grobid-0.9.1-crf.tar"
  fi
fi
if [[ -f "$GROBID_DIR/.env" ]]; then
  $COMPOSE --env-file "$GROBID_DIR/.env" -f "$GROBID_DIR/docker-compose.yml" up -d
else
  $COMPOSE -f "$GROBID_DIR/docker-compose.yml" up -d
fi

echo "==> 等待 GROBID 就绪（最多 180 秒）"
GROBID_PORT="${GROBID_PORT:-8070}"
for i in $(seq 1 60); do
  if curl -fsS "http://127.0.0.1:${GROBID_PORT}/api/isalive" 2>/dev/null | grep -q true; then
    break
  fi
  if [[ "$i" -eq 60 ]]; then
    echo "GROBID 未在预期时间内就绪，请查看：docker logs researchos-grobid" >&2
    exit 1
  fi
  sleep 3
done

echo "==> 可选服务已就绪"
docker ps --filter "name=researchos-neo4j" --filter "name=researchos-grobid"
