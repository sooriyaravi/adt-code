#!/usr/bin/env bash
# deploy.sh - build TimeWise from GitHub and put it live on the server.
#
# Usage (in Azure Cloud Shell):
#   cd ~ && rm -rf adt-code && git clone https://github.com/sooriyaravi/adt-code.git
#   bash adt-code/deploy.sh
#
# What it does:
#   1. Finds the Azure server that runs the timewise-all-in-one image
#   2. Builds your latest GitHub code into a new image (new tag, never overwrites)
#   3. Asks you to confirm, then switches the server to the new image
#   4. Waits until the website answers again
#
# Needs: Contributor access on the server (ask your admin).

set -euo pipefail

REPO_URL="https://github.com/sooriyaravi/adt-code.git"
REGISTRY="arrowdatatechacr"
IMAGE_NAME="timewise-all-in-one"
SITE_URL="https://arrowdatatech.com"
TAG="v$(date +%Y-%m-%d-%H%M)"
FULL_IMAGE="${REGISTRY}.azurecr.io/${IMAGE_NAME}:${TAG}"

say()  { printf '\n\033[1;34m== %s\033[0m\n' "$*"; }
ok()   { printf '\033[1;32m%s\033[0m\n' "$*"; }
fail() { printf '\n\033[1;31mSTOP: %s\033[0m\n' "$*"; exit 1; }

# ---------------------------------------------------------------- 1. find server
say "Step 1/4: Finding the server that runs ${IMAGE_NAME}"
TARGET_TYPE=""; TARGET_NAME=""; TARGET_RG=""; ACI_USES_LATEST="no"

# App Service (Web App for Containers)
while IFS=$'\t' read -r name rg; do
  [[ -z "${name:-}" ]] && continue
  fx=$(az webapp config show -g "$rg" -n "$name" --query linuxFxVersion -o tsv 2>/dev/null || true)
  if [[ "$fx" == *"$IMAGE_NAME"* ]]; then
    TARGET_TYPE="webapp"; TARGET_NAME="$name"; TARGET_RG="$rg"; break
  fi
done < <(az webapp list --query "[].[name,resourceGroup]" -o tsv 2>/dev/null || true)

# Container Apps
if [[ -z "$TARGET_TYPE" ]]; then
  az extension add --name containerapp --only-show-errors >/dev/null 2>&1 || true
  read -r name id < <(az containerapp list \
      --query "[?contains(to_string(@), '${IMAGE_NAME}')] | [0].{n:name, i:id}" -o tsv 2>/dev/null) || true
  if [[ -n "${name:-}" ]]; then
    TARGET_TYPE="containerapp"; TARGET_NAME="$name"; TARGET_RG="$(echo "$id" | cut -d/ -f5)"
  fi
fi

# Container Instances
if [[ -z "$TARGET_TYPE" ]]; then
  read -r name id < <(az container list \
      --query "[?contains(to_string(@), '${IMAGE_NAME}')] | [0].{n:name, i:id}" -o tsv 2>/dev/null) || true
  if [[ -n "${name:-}" ]]; then
    rg="$(echo "$id" | cut -d/ -f5)"
    TARGET_TYPE="aci"; TARGET_NAME="$name"; TARGET_RG="$rg"
    imgs=$(az container show -g "$rg" -n "$name" --query "to_string(containers[].image)" -o tsv 2>/dev/null || true)
    [[ "$imgs" == *"${IMAGE_NAME}:latest"* ]] && ACI_USES_LATEST="yes"
  fi
fi

if [[ -z "$TARGET_TYPE" ]]; then
  fail "No server running ${IMAGE_NAME} is visible to your account.
Either you don't have access yet, or the server is a virtual machine.
Ask your admin, and run this to see what you can access:
  az resource list --query \"[].{Name:name, Group:resourceGroup, Type:type}\" -o table"
fi
if [[ "$TARGET_TYPE" == "aci" && "$ACI_USES_LATEST" != "yes" ]]; then
  fail "Found Container Instance '${TARGET_NAME}', but it uses a fixed image version.
It can't be updated safely by this script. Ask your admin to deploy ${IMAGE_NAME}."
fi
[[ -n "$TARGET_RG" ]] || fail "Found ${TARGET_NAME} but could not read its resource group."
ok "Found: ${TARGET_TYPE} '${TARGET_NAME}' in resource group '${TARGET_RG}'"

CURRENT_IMAGE=""; CURRENT_REGISTRY=""
if [[ "$TARGET_TYPE" == "containerapp" ]]; then
  CURRENT_IMAGE=$(az containerapp show -g "$TARGET_RG" -n "$TARGET_NAME" \
      --query "properties.template.containers[0].image" -o tsv)
  CURRENT_REGISTRY="${CURRENT_IMAGE%%.azurecr.io/*}"
  echo "Currently running: ${CURRENT_IMAGE}"
  # Prefer the registry the app already uses, if this account can reach it.
  if [[ "$CURRENT_IMAGE" == *.azurecr.io/* ]] && az acr show -n "$CURRENT_REGISTRY" -o none 2>/dev/null; then
    REGISTRY="$CURRENT_REGISTRY"
  fi
  FULL_IMAGE="${REGISTRY}.azurecr.io/${IMAGE_NAME}:${TAG}"
fi

# ---------------------------------------------------------------- 2. build
say "Step 2/4: Building your code into ${FULL_IMAGE} (about 4 minutes)"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
if [[ -f "$SCRIPT_DIR/Dockerfile" ]]; then
  SRC="$SCRIPT_DIR"
  git -C "$SRC" log -1 --format='Code version: %h  "%s"  (%cr)' 2>/dev/null || true
else
  SRC="$(mktemp -d)"
  git clone --depth 1 "$REPO_URL" "$SRC"
fi

IMAGES=(--image "${IMAGE_NAME}:${TAG}")
[[ "$TARGET_TYPE" == "aci" ]] && IMAGES+=(--image "${IMAGE_NAME}:latest")
if ! az acr build --registry "$REGISTRY" "${IMAGES[@]}" "$SRC"; then
  if [[ "$REGISTRY" != "arrowdatatechacr" ]]; then
    echo "Could not build in ${REGISTRY} (probably no push permission). Using arrowdatatechacr instead."
    REGISTRY="arrowdatatechacr"
    FULL_IMAGE="${REGISTRY}.azurecr.io/${IMAGE_NAME}:${TAG}"
    az acr build --registry "$REGISTRY" "${IMAGES[@]}" "$SRC" \
      || fail "The build failed. The live website was NOT changed. Check the error above."
  else
    fail "The build failed. The live website was NOT changed. Check the error above."
  fi
fi
ok "Build finished: ${FULL_IMAGE}"

# ---------------------------------------------------------------- 3. deploy
say "Step 3/4: Ready to update the live website"
echo "Server : ${TARGET_TYPE} '${TARGET_NAME}' (${TARGET_RG})"
echo "Image  : ${FULL_IMAGE}"
echo "The website will be down for about 3-4 minutes while it restarts."
read -r -p "Type yes to deploy now: " answer
[[ "$answer" == "yes" ]] || fail "Cancelled. Image is built but NOT deployed. Website unchanged."

case "$TARGET_TYPE" in
  webapp)
    az webapp config set -g "$TARGET_RG" -n "$TARGET_NAME" \
      --linux-fx-version "DOCKER|${FULL_IMAGE}" -o none
    az webapp restart -g "$TARGET_RG" -n "$TARGET_NAME" ;;
  containerapp)
    if [[ "$REGISTRY" != "$CURRENT_REGISTRY" ]]; then
      echo "Giving the app permission to pull from ${REGISTRY}..."
      pw=$(az acr credential show -n "$REGISTRY" --query 'passwords[0].value' -o tsv)
      az containerapp registry set -g "$TARGET_RG" -n "$TARGET_NAME" \
        --server "${REGISTRY}.azurecr.io" --username "$REGISTRY" --password "$pw" -o none
    fi
    az containerapp update -g "$TARGET_RG" -n "$TARGET_NAME" --image "$FULL_IMAGE" -o none
    echo "To go back to the previous version later, run:"
    echo "  az containerapp update -g $TARGET_RG -n $TARGET_NAME --image $CURRENT_IMAGE" ;;
  aci)
    az container restart -g "$TARGET_RG" -n "$TARGET_NAME" ;;
esac
ok "Deploy command sent."

# ---------------------------------------------------------------- 4. check
say "Step 4/4: Waiting for ${SITE_URL} to come back (up to 10 minutes)"
sleep 30
for i in $(seq 1 30); do
  code=$(curl -s -o /dev/null -w "%{http_code}" --max-time 20 "$SITE_URL" || true)
  if [[ "$code" == "200" ]]; then
    ok "Website is up (HTTP 200)."
    curl -sI "$SITE_URL" | grep -i '^last-modified' || true
    echo "If last-modified shows today's date, your new code is live."
    echo "Open ${SITE_URL} and press Ctrl+Shift+R."
    exit 0
  fi
  echo "  still starting... (HTTP ${code}, check ${i}/30)"
  sleep 20
done
fail "Website did not answer within 10 minutes. Check logs or tell your admin.
To roll back, ask your admin to switch back to the previous image tag."