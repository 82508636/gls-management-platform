#!/usr/bin/env bash
# Preflight only. This is NOT a production deployment script yet.
set -Eeuo pipefail
umask 077

usage() {
  printf '%s\n' \
    'Uso: release.sh --check <manifesto.json> <compose.production.yaml> <production.env>' \
    '     release.sh --apply' \
    '' \
    '--check apenas valida o manifesto e o Compose resolvido; não altera contentores.' \
    '--apply está bloqueado até existir verificação real de backups e de schema.'
}

if [[ "${1:-}" == "--apply" ]]; then
  printf '%s\n' 'Publicação bloqueada: faltam verificações reais de backup/restauro e compatibilidade do schema.' >&2
  exit 3
fi
if [[ "${1:-}" == "--help" && "$#" -eq 1 ]]; then usage; exit 0; fi
if [[ "${1:-}" != "--check" || "$#" -ne 4 ]]; then usage >&2; exit 2; fi

manifest=$2
compose_file=$3
env_file=$4
if [[ ! -f "$manifest" || ! -f "$compose_file" || ! -f "$env_file" ]]; then
  printf '%s\n' 'Manifesto, Compose e ficheiro de ambiente têm de existir.' >&2
  exit 2
fi
if [[ "${compose_file##*/}" != 'compose.production.yaml' ]]; then
  printf '%s\n' 'É necessário um ficheiro próprio chamado compose.production.yaml; não usar ficheiros dev/test.' >&2
  exit 2
fi
for command in jq docker mktemp; do
  if ! command -v "$command" >/dev/null 2>&1; then
    printf 'Dependência necessária indisponível: %s\n' "$command" >&2
    exit 2
  fi
done

# Names are intentionally fixed to this repository, not supplied by the caller.
readonly image_prefix='ghcr.io/82508636/ltft-'
if ! jq -e --arg prefix "$image_prefix" '
  type == "object" and
  (.commit | type == "string" and test("^[0-9a-f]{40}$")) and
  (.images | type == "object" and
    (keys | sort) == (["api-gateway", "catalog-service", "customer-service", "identity-service",
      "pickup-service", "pricing-service", "shipment-service", "supplier-service",
      "workforce-service", "frontend"] | sort) and
    all(to_entries[]; .key as $name | .value | type == "string" and
      test("^" + $prefix + $name + "@sha256:[0-9a-f]{64}$")))
' "$manifest" >/dev/null; then
  printf '%s\n' 'Manifesto inválido: é necessário o commit e os dez digests do registo autorizado.' >&2
  exit 2
fi

# Environment values are public image references, never credentials.
export LTFT_RELEASE_SHA
LTFT_RELEASE_SHA=$(jq -r '.commit' "$manifest")
export LTFT_IMAGE_API_GATEWAY LTFT_IMAGE_CATALOG_SERVICE LTFT_IMAGE_CUSTOMER_SERVICE
export LTFT_IMAGE_IDENTITY_SERVICE LTFT_IMAGE_PICKUP_SERVICE LTFT_IMAGE_PRICING_SERVICE
export LTFT_IMAGE_SHIPMENT_SERVICE LTFT_IMAGE_SUPPLIER_SERVICE LTFT_IMAGE_WORKFORCE_SERVICE LTFT_IMAGE_FRONTEND
LTFT_IMAGE_API_GATEWAY=$(jq -r '.images["api-gateway"]' "$manifest")
LTFT_IMAGE_CATALOG_SERVICE=$(jq -r '.images["catalog-service"]' "$manifest")
LTFT_IMAGE_CUSTOMER_SERVICE=$(jq -r '.images["customer-service"]' "$manifest")
LTFT_IMAGE_IDENTITY_SERVICE=$(jq -r '.images["identity-service"]' "$manifest")
LTFT_IMAGE_PICKUP_SERVICE=$(jq -r '.images["pickup-service"]' "$manifest")
LTFT_IMAGE_PRICING_SERVICE=$(jq -r '.images["pricing-service"]' "$manifest")
LTFT_IMAGE_SHIPMENT_SERVICE=$(jq -r '.images["shipment-service"]' "$manifest")
LTFT_IMAGE_SUPPLIER_SERVICE=$(jq -r '.images["supplier-service"]' "$manifest")
LTFT_IMAGE_WORKFORCE_SERVICE=$(jq -r '.images["workforce-service"]' "$manifest")
LTFT_IMAGE_FRONTEND=$(jq -r '.images.frontend' "$manifest")

# Compose may resolve credentials; keep its output private and never print it.
resolved=$(mktemp "${TMPDIR:-/tmp}/ltft-production-compose.XXXXXXXX")
trap 'rm -f -- "$resolved"' EXIT
if ! docker compose --project-name ltft-production --env-file "$env_file" -f "$compose_file" \
  config --format json >"$resolved" 2>/dev/null; then
  printf '%s\n' 'Não foi possível resolver o Compose de produção.' >&2
  exit 2
fi

if ! jq -e --slurpfile manifest "$manifest" '
  .services as $services |
  ["api-gateway", "catalog-service", "customer-service", "identity-service", "pickup-service",
   "pricing-service", "shipment-service", "workforce-service", "frontend"] as $required |
  ["catalog-service", "customer-service", "identity-service", "pickup-service", "pricing-service",
   "shipment-service", "supplier-service", "workforce-service"] as $databases |
  ($services | type == "object") and
  all($required[]; $services[.] != null) and
  all($manifest[0].images | keys[]; . as $name |
    if $services[$name] == null then $name == "supplier-service"
    else $services[$name].image == $manifest[0].images[$name] and
      ($services[$name].build == null) and
      ($services[$name].healthcheck != null) and
      (($services[$name].healthcheck.disable // false) != true) and
      (($services[$name].healthcheck.test // []) | index("NONE") | not)
    end) and
  all($databases[]; . as $name |
    if $services[$name] == null then $name == "supplier-service"
    else (($services[$name].environment.SPRING_FLYWAY_ENABLED // "") | ascii_downcase) == "false"
    end)
' "$resolved" >/dev/null; then
  printf '%s\n' 'Compose inválido: confira serviços, digests, healthchecks e Flyway explicitamente desativado.' >&2
  exit 2
fi

printf '%s\n' 'Verificações básicas do manifesto e Compose passaram. Nenhum serviço foi alterado.'
printf '%s\n' 'Isto não verifica backups, restauro, segurança, migrações, compatibilidade do schema ou disponibilidade.'
printf '%s\n' 'A publicação continua bloqueada até existir um procedimento de produção verificado.'
