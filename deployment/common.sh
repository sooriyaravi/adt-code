#!/usr/bin/env bash
set -euo pipefail
SUB='726ff4a6-9384-4829-8eda-3b6b8d332c40'
RG='Cloudlogic-websites'
APP='adt-timewise'
CONTAINER='timewise'
ACR='arrowdatatechacr'
REPO='timewise-all-in-one'
REMOTE='https://github.com/sooriyaravi/adt-code.git'
URL='https://arrowdatatech.com'
MIGRATIONS='backend/adt-production-report/src/main/resources/db/migration/'
die(){ echo "STOP: $*" >&2; exit 1; }
azure(){ az "$@" --subscription "$SUB" --only-show-errors; }
app(){ azure containerapp show -g "$RG" -n "$APP" --query "$1" -o tsv; }
revision_image(){ azure containerapp revision show -g "$RG" -n "$APP" --revision "$1" --query "properties.template.containers[?name=='$CONTAINER'].image | [0]" -o tsv; }
check_tools(){ for x in az git curl; do command -v "$x" >/dev/null || die "$x missing"; done; azure account show --query id -o tsv >/dev/null; }
check_mode(){ [[ $(app properties.configuration.activeRevisionsMode) == Single ]] || die 'Expected Single revision mode. No changes made.'; }
check_traffic(){ [[ $(app 'properties.configuration.ingress.traffic | length(@)') == 1 && $(app 'properties.configuration.ingress.traffic[0].latestRevision') == true && $(app 'properties.configuration.ingress.traffic[0].weight') == 100 ]] || die 'Unexpected traffic configuration. Inspect manually.'; }
check_stable(){ check_mode; check_traffic; local latest ready; latest=$(app properties.latestRevisionName); ready=$(app properties.latestReadyRevisionName); [[ -n $ready && $latest == "$ready" && $(app properties.runningStatus) == Running ]] || die 'Application is not in expected stable state. Run status.sh.'; printf '%s\n' "$ready"; }
confirm(){ local answer; read -r -p "$1 " answer || die 'Confirmation not received'; [[ $answer == "$2" ]] || die 'Cancelled'; }
wait_ready(){ local rev=$1 image=$2 latest ready actual; for ((i=0;i<40;i++)); do latest=$(app properties.latestRevisionName); ready=$(app properties.latestReadyRevisionName); echo "Latest: $latest | Ready: $ready"; [[ $latest == "$rev" ]] || die 'Unexpected latest revision; inspect status, do not redeploy.'; if [[ $ready == "$rev" && $(app properties.runningStatus) == Running ]]; then actual=$(revision_image "$rev"); [[ $actual == "$image" ]] || die 'Image mismatch'; echo "Azure ready: $rev"; if curl -fsS --connect-timeout 10 --max-time 30 -o /dev/null "$URL/"; then echo 'Public homepage returned HTTP success. Verify login, employee data and changed features manually.'; else die 'Homepage check failed; investigate before any rollback.'; fi; return; fi; sleep 15; done; die 'Readiness not confirmed within polling limit. Inspect status and logs; do not blindly retry.'; }
