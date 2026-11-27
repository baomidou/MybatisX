#!/usr/bin/env bash
set -euo pipefail

# Local offline-first Gradle orchestration wrapper for MybatisX SQL & MyBatis formatter.
# Usage:
#   ./scripts/sql-format.sh format [target_dir] [config_file] [dialect] [preset]
#   ./scripts/sql-format.sh check  [target_dir] [config_file] [dialect] [preset]
#   ./scripts/sql-format.sh idempotency [target_dir] [config_file]
#   ./scripts/sql-format.sh test
#   SQL_FORMAT_ONLINE=1 ./scripts/sql-format.sh test   # force online dependency resolution

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
cd "${ROOT_DIR}"

CMD="${1:-check}"
TARGET="${2:-sample/mybatis3-demo/src/main/resources/mapper}"
CONFIG="${3:-config/sql-formatter.example.yml}"
DIALECT="${4:-}"
PRESET="${5:-}"

GRADLE_FLAGS=(--build-cache)
if [[ "${SQL_FORMAT_ONLINE:-0}" != "1" ]]; then
  GRADLE_FLAGS+=(--offline)
fi

build_props() {
  local props=("-PformatTarget=${TARGET}")
  if [[ -n "${CONFIG}" && -f "${CONFIG}" ]]; then
    props+=("-PformatConfig=${CONFIG}")
  fi
  if [[ -n "${DIALECT}" ]]; then
    props+=("-PformatDialect=${DIALECT}")
  fi
  if [[ -n "${PRESET}" ]]; then
    props+=("-PformatPreset=${PRESET}")
  fi
  echo "${props[@]}"
}

case "${CMD}" in
  format)
    read -r -a PROPS <<< "$(build_props)"
    ./gradlew "${GRADLE_FLAGS[@]}" formatSql "${PROPS[@]}"
    ;;
  check)
    read -r -a PROPS <<< "$(build_props)"
    ./gradlew "${GRADLE_FLAGS[@]}" checkSqlFormat "${PROPS[@]}"
    ;;
  idempotency)
    ./gradlew "${GRADLE_FLAGS[@]}" compileJava
    java -cp "build/classes/java/main" \
      com.baomidou.plugin.idea.mybatisx.format.cli.SqlFormatterCli \
      --mode=idempotency --target="${TARGET}" \
      $( [[ -n "${CONFIG}" && -f "${CONFIG}" ]] && echo "--config=${CONFIG}" )
    ;;
  test)
    ./gradlew "${GRADLE_FLAGS[@]}" formatSqlTest --info
    ;;
  *)
    echo "Unknown command: ${CMD}. Expected: format | check | idempotency | test" >&2
    exit 2
    ;;
esac
