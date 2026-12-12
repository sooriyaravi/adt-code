# Salary Credit — Bank Transfer Preparation (TEST ONLY)

## Scope

This update builds on Phase 1 (`V99`). It never calls a bank or transfers money. A successful simulation is not a real credited salary. The existing manual payment ledger and Attendance statuses remain separate. The real payment page rejects references beginning `TEST-`. Indian Bank is only a configurable planned provider; selecting it does not connect to the bank.

### Local testing on Windows

Use a disposable local development database and fictional bank details. Back up the database before migrations. Extract the full project into a clean folder, or merge changed files carefully. Keep local build manifests, assets, configuration and all unrelated files. This package merges source changes into the latest compact-column/bulk-group version.

From the parent of your project, adjust the path if your extracted folder differs:

```powershell
cd '.\ArrowDataTech - Production\backend\adt-production-report'
# Generate a temporary 256-bit encryption key for a disposable development database.
# Do not run this on every startup. Do not reuse the test key in production.
$bytes = New-Object byte[] 32
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
$rng.GetBytes($bytes)
$rng.Dispose()
$env:PAYROLL_BANK_ENCRYPTION_KEY = [Convert]::ToBase64String($bytes)
.\mvnw.cmd clean test
.\mvnw.cmd spring-boot:run
```

For a persistent database, create the key once and provision the same key on each instance and restart, using an approved secret store. Never commit the key, print it, paste it into chat or include it in frontend environment variables. Azure deployment should use an authorized Key Vault secret reference / server-side environment variable. Losing or changing the key makes previously encrypted account numbers unrecoverable; a production key rotation procedure is not implemented. Missing or invalid key blocks saving bank details; it does not block startup or existing manual salary functionality.

In a separate PowerShell terminal, enter the frontend directory, then run `npm ci` (first time or changed dependencies) and `npm start`. Verify original V99–V103 and V104 are present, exactly once each; do not replace or renumber historical migrations. Back up the database, review Flyway history (including any deleted entries) and resolve mismatches before startup. The merged archive restores original V99–V103 and retains V104. No new migration is introduced. Existing automatic Flyway repair in the base project is unchanged.

## Admin workflow

1. User > Actions > Bank Details (or Salary Credit > Bank Transfer (Test) > Add). The User entry resolves the linked Attendance employee; standalone Attendance employees can be configured directly in Salary Credit. Enter fictional account details, confirm account number, IFSC and account type, and mark manually reviewed. Full account numbers are not returned by API. The format check is not beneficiary verification.
2. Salary Credit > Bank Transfer (Test). Select a current or past month, select eligible employees (1–500) and confirm eligibility. Hidden, non-positive, credited, legacy credited, unreviewed or already-active/successful test rows cannot be selected.
3. Prepare Test Batch with a date today or in the future. Draft contains immutable salary and bank-version snapshots. Approve Test separately; cancel and prepare a fresh batch if either snapshot changes.
4. View approved batch > choose all successful or deliberately fail one employee > confirm mock service > Simulate Bank Transfer. Test references begin `TEST-`. For failed rows, prepare a new batch; successful rows cannot be duplicated in the same month. Draft/approved batches may be cancelled. All amounts are derived from the existing Attendance formula, which remains unchanged.
5. Test Batch History > View shows individual test results and audit events. Real Payment Records is the existing actual-payment ledger; only record a genuine external payment there.
6. Bank Configuration defaults to automatic tests disabled. Admin may enable automatic execution of already approved, due test batches. The scheduler checks once a minute in IST, processes up to 50 due batches per pass, and uses the approver as the recorded actor with a scheduled-event description. It does not create recurring payroll batches, initiate actual monthly transfers or auto-approve anything. Bank and salary changes invalidate an approved batch at execution. Refresh to see scheduled results.

## Permissions — Admin only

Salary Credit and User > Bank Details are available only to the Admin role. All salary-credit and payroll-bank APIs require the Admin role and recheck the user's active Admin assignment in the database. Previously granted salary/payroll permission codes cannot authorize non-Admins. Page Access does not expose these pages as delegable options. Existing Attendance access and unrelated permissions are unchanged. Scheduled simulations only execute if the recorded approver is still an active Admin.

## Before live integration

Obtain official corporate API documentation, authorized sandbox access, company account authorization and bank-specific security requirements. Do not provide credentials through chat. No provider integration exists yet; production mode is deliberately unavailable. Bank account numbers use AES-256-GCM with a random nonce and employee-bound authenticated data. Bank name, holder name, IFSC and last four digits remain in restricted DB columns; encrypt/limit other personal metadata as required by company policy. Use HTTPS, least-privilege DB access and secure backups. No bank upload file has been generated because the official bank template is not confirmed.

Full application compilation, PostgreSQL migration and concurrent integration testing are required on a development system before deployment. In particular verify that simulated results never change the real payment ledger or Attendance statuses, and that duplicate, stale, unauthorized and invalid requests are rejected.
