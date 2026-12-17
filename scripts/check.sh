#!/usr/bin/env bash
# The same component checks are used locally and by GitHub Actions.
set -euo pipefail
project_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
component="${1:-all}"

maven=(mvn --batch-mode --no-transfer-progress)
if [[ -n "${CI_MAVEN_REPO:-}" ]]; then maven+=("-Dmaven.repo.local=${CI_MAVEN_REPO}"); fi
if [[ -n "${CI_MAVEN_SETTINGS:-}" ]]; then maven+=(--settings "${CI_MAVEN_SETTINGS}"); fi
if [[ "${CI_MAVEN_OFFLINE:-0}" == 1 ]]; then maven+=(--offline); fi
# A local .env must never switch a test job to a real provider or an unrelated configuration.
maven+=("-Dspring.config.import=optional:file:${project_root}/.local-validation/no-ci-env.properties")

node_version() {
  node -e 'if (process.versions.node.split(".")[0] !== "22") { console.error("Select Node 22 using .nvmrc before running these checks"); process.exit(1); }'
}

case "$component" in
  backend-h2)
    cd "${project_root}/Backend"
    "${maven[@]}" verify
    ;;
  backend-postgres)
    : "${CI_DATABASE_URL:?Set CI_DATABASE_URL to a fresh loopback PostgreSQL test database}"
    : "${CI_DATABASE_USERNAME:?Set CI_DATABASE_USERNAME}"
    : "${CI_DATABASE_PASSWORD:?Set CI_DATABASE_PASSWORD}"
    # Refuse the application's usual databases. This suite persists fixed idempotency keys.
    python3 - "$CI_DATABASE_URL" <<'PY'
import re,sys
from urllib.parse import urlparse
url=sys.argv[1]
if not url.startswith('jdbc:postgresql://'):
    raise SystemExit('A PostgreSQL JDBC URL is required')
parsed=urlparse(url[5:])
if (parsed.hostname not in {'localhost','127.0.0.1','::1'} or parsed.username or parsed.password
        or parsed.query or parsed.fragment or not re.fullmatch(r'/notificaciones_ci_[a-z0-9_]+',parsed.path)):
    raise SystemExit('Use a fresh loopback database named notificaciones_ci_* without URL credentials')
PY
    cd "${project_root}/Backend"
    "${maven[@]}" \
      "-Dspring.datasource.url=${CI_DATABASE_URL}" \
      "-Dspring.datasource.username=${CI_DATABASE_USERNAME}" \
      "-Dspring.datasource.password=${CI_DATABASE_PASSWORD}" \
      -Dspring.datasource.driver-class-name=org.postgresql.Driver \
      -Dspring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect test
    ;;
  frontend)
    node_version
    cd "${project_root}/FrontEnd"
    npm ci
    npm run lint
    npm run test:ci
    npm run build
    npm audit --audit-level=high
    ;;
  blockchain)
    node_version
    cd "${project_root}/Blockchain"
    npm ci
    npm run build
    npm run typecheck
    npm run lint
    npm run coverage:ci
    # Coverage instruments artifacts; deploy only a normal compilation.
    npm run build
    npm audit --audit-level=high
    ;;
  all)
    bash "${project_root}/scripts/check.sh" backend-h2
    bash "${project_root}/scripts/check.sh" frontend
    bash "${project_root}/scripts/check.sh" blockchain
    ;;
  *)
    printf 'Usage: bash scripts/check.sh [backend-h2|backend-postgres|frontend|blockchain|all]\n' >&2
    exit 2
    ;;
esac
