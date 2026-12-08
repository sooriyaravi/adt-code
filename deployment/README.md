# Timewise production deployment

Manual, approval-gated deployment for the existing `adt-timewise` Azure Container App. No new infrastructure or credentials. Requires existing authorized Azure Cloud Shell access, Bash, Git, curl and Azure CLI.

## Install once
Extract the ZIP into the root of your local `adt-code` repository, preserving the `deployment/` folder. Review the scripts, commit the folder and push to `main`. The test assertion correction discussed earlier is separate; make and review that change in your local repository rather than assuming it was saved from ephemeral Cloud Shell.

## Each release
1. Test frontend and backend locally; review the exact commit, migration scripts and startup behavior. Confirm production backup and recovery availability. Before releasing this build, have the database administrator complete and validate [the V90–V94 history reconciliation](flyway-history-reconcile-v90-v94.md). Push the tested commit to `main` only after the release gate is satisfied.
2. Open Azure Cloud Shell (Bash) with your authorized account. Clone into a new temporary directory:
   ```bash
   D=$(mktemp -d)
   git clone --branch main https://github.com/sooriyaravi/adt-code.git "$D/adt-code" && cd "$D/adt-code"
   ```
3. `bash deployment/status.sh` (read-only)
4. `bash deployment/deploy.sh` — clones the current main branch separately; verify the printed commit is the one tested. Explicit approvals are required. The script queues a unique image build without log streaming, polls the build run, verifies the digest, records the prior revision and copies its configuration with the new image. Keep the printed rollback revision and run ID in your release notes.
5. After Azure readiness and homepage HTTP check, manually verify login, employee records, attendance, Work Details and your changes.

## Rollback
Run `bash deployment/status.sh`, identify a known-good revision with its correct image, then `bash deployment/rollback.sh` followed by that exact revision name as an argument. This is a production change and requires explicit confirmation. Revision copy does not undo database changes or app-level settings. Older images must remain available. Never use the accidental `adt-timewise--0000001` revision.

## Limits
- Uses subscription 726ff4a6-9384-4829-8eda-3b6b8d332c40, resource group Cloudlogic-websites, registry arrowdatatechacr, app adt-timewise, container timewise, Single revision mode and 100% latest-revision routing.
- The script does not execute application tests, inspect production DB backups or prove migration compatibility; confirmations are manual gates, not automatic tests. The revision suffix is only a source-commit hint, not a trusted database baseline. Unknown baseline or changed migration files require explicit database review.
- Flyway migrate may change production data or migration metadata even before readiness. The production profile again loads V00–V94 from the primary migration directory and does not run automatic repair. Production schema has reportedly received V90–V94 manually, while Flyway history remains at V89; follow the reviewed reconciliation procedure before starting this build. Verify backup/restore and compatibility; application rollback is not database rollback. Do not approve if these checks cannot be completed.
- No automatic retry or rollback. If an Azure call fails, inspect status/run history before retrying. If a build has no log access, run status may still be available. Cloud Shell is ephemeral; save release details externally.
- Avoid concurrent releases and verify no independent CI/CD pipeline changes production. The pre-deployment check reduces but does not eliminate races.
- A GitHub push alone does not trigger these scripts. They do not create a GitHub Actions workflow. No secret values are embedded.

References: https://learn.microsoft.com/en-us/cli/azure/acr ; https://learn.microsoft.com/en-us/cli/azure/containerapp/revision ; https://learn.microsoft.com/en-us/azure/container-apps/revisions
