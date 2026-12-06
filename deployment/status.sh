#!/usr/bin/env bash
set -euo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"
check_tools
azure containerapp show -g "$RG" -n "$APP" --query "{Status:properties.runningStatus,Mode:properties.configuration.activeRevisionsMode,Latest:properties.latestRevisionName,Ready:properties.latestReadyRevisionName,Image:properties.template.containers[?name=='$CONTAINER'].image | [0]}" -o table
azure containerapp revision list -g "$RG" -n "$APP" --all -o table
curl -sS --connect-timeout 10 --max-time 30 -o /dev/null -w 'Homepage HTTP status: %{http_code}\n' "$URL/"
