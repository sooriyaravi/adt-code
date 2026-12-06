#!/usr/bin/env bash
set -euo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"
check_tools
OLD=$(check_stable)
OLD_IMAGE=$(revision_image "$OLD")
[[ -n $OLD_IMAGE && $OLD_IMAGE != None ]] || die 'Cannot identify rollback image'
[[ $(app "properties.configuration.registries[?server=='$ACR.azurecr.io'].identity | [0]") == */id-adt-timewise ]] || die 'Expected registry managed identity missing'
WORK=$(mktemp -d)
trap 'rm -rf -- "$WORK"' EXIT
git clone --branch main --single-branch "$REMOTE" "$WORK/src"
cd "$WORK/src"
COMMIT=$(git rev-parse HEAD)
SHORT=$(git rev-parse --short=7 HEAD)
[[ -f Dockerfile ]] || die 'Dockerfile missing'
echo "Source: $COMMIT"
echo "Rollback revision: $OLD"
echo "Rollback image: $OLD_IMAGE"
# Revision suffix identifies the source of normal deployments; rollback/legacy revisions may need manual review.
BASE=''
if [[ $OLD =~ --git-([0-9a-f]{7,})- ]]; then BASE=${BASH_REMATCH[1]}; fi
if [[ -n $BASE ]] && git cat-file -e "$BASE^{commit}" 2>/dev/null && git diff --quiet "$BASE" "$COMMIT" -- "$MIGRATIONS"; then
  echo 'Migration files unchanged relative to the commit encoded in the current revision name (not a live DB audit).'
else
  echo 'Migration files changed or baseline unknown. Review pending SQL, checksums, backup and recovery before proceeding.'
  confirm 'Type DATABASE-VERIFIED only if these checks are complete:' DATABASE-VERIFIED
fi
confirm "Type TESTED only if frontend/backend tests for $COMMIT passed and production backup/recovery has been verified:" TESTED
TAG="git-$SHORT-$(date -u +%Y%m%d%H%M%S)"
echo "Submitting $REPO:$TAG (ACR build may incur charges)."
RUN=$(azure acr build -r "$ACR" --image "$REPO:$TAG" --no-wait --query runId -o tsv .)
[[ $RUN =~ ^[a-zA-Z0-9]+$ && $RUN != None ]] || die "Could not identify build run. Check ACR run history before retrying. Tag: $TAG"
echo "Build run: $RUN"
STATUS=''
for ((i=0;i<80;i++)); do
  STATUS=$(azure acr task show-run -r "$ACR" --run-id "$RUN" --query status -o tsv)
  echo "Build $RUN: $STATUS"
  case "$STATUS" in Succeeded) break;; Queued|Started|Running) sleep 15;; *) die "Build ended or unknown status: $STATUS";; esac
done
[[ $STATUS == Succeeded ]] || die 'Build polling limit reached; check run status before retrying'
DIGEST=$(azure acr task show-run -r "$ACR" --run-id "$RUN" --query "outputImages[?repository=='$REPO' && tag=='$TAG' && registry=='$ACR.azurecr.io'].digest | [0]" -o tsv)
[[ $DIGEST =~ ^sha256:[0-9a-f]{64}$ ]] || die 'Cannot verify expected output digest'
IMAGE="$ACR.azurecr.io/$REPO@$DIGEST"
SUFFIX="git-$SHORT-$(date -u +%Y%m%d%H%M%S)"
NEW="$APP--$SUFFIX"
echo "Verified image: $IMAGE"
echo "New revision: $NEW"
echo "Previous revision for rollback: $OLD"
confirm 'Type DEPLOY to update the live website:' DEPLOY
[[ $(check_stable) == "$OLD" && $(revision_image "$OLD") == "$OLD_IMAGE" ]] || die 'Production changed since build; inspect before deploying'
azure containerapp revision copy -g "$RG" -n "$APP" --from-revision "$OLD" --container-name "$CONTAINER" --image "$IMAGE" --revision-suffix "$SUFFIX" -o none
echo "Submitted: $NEW | Rollback target: $OLD"
wait_ready "$NEW" "$IMAGE"
