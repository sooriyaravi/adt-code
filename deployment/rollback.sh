#!/usr/bin/env bash
set -euo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"
check_tools
check_mode
check_traffic
[[ $# == 1 && $1 == "$APP--"* ]] || die 'Usage: bash deployment/rollback.sh <known-good revision name>'
TARGET=$1
IMAGE=$(revision_image "$TARGET")
[[ -n $IMAGE && $IMAGE != None ]] || die 'Target image not found'
[[ $TARGET != "$APP--0000001" && $IMAGE != *:VERSION_TAG ]] || die 'Known accidental revision is not a recovery target'
LATEST=$(app properties.latestRevisionName)
echo "Current latest: $LATEST"
echo "Restore revision: $TARGET"
echo "Restore image: $IMAGE"
echo 'Rollback restores application revision configuration, NOT database contents or app-level secrets. Older images must still be accessible and compatible with current DB.'
confirm 'Type ROLLBACK only after verifying target and database compatibility:' ROLLBACK
[[ $(app properties.latestRevisionName) == "$LATEST" ]] || die 'Production changed; inspect manually'
SUFFIX="rollback-$(date -u +%Y%m%d%H%M%S)"
azure containerapp revision copy -g "$RG" -n "$APP" --from-revision "$TARGET" --revision-suffix "$SUFFIX" -o none
wait_ready "$APP--$SUFFIX" "$IMAGE"
