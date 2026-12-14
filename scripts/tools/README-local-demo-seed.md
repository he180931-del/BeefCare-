# BeefCare local demo seed

## Canonical entrypoint (FE-07 / FE-14 / FE-15 / FE-23)

Use [`beefcare-local-demo-seed-v1.ps1`](beefcare-local-demo-seed-v1.ps1). It is
the versioned, farm-scoped entrypoint for the shared local demo. It discovers
the farm and IDs through the authenticated API, prompts for the local password
when `BEEFCARE_DEV_PASSWORD` is absent, is dry-run by default, and uses
deterministic sentinels plus idempotency keys for Apply.

```powershell
$env:BEEFCARE_DEV_PASSWORD = '<your local value>'
pwsh -NoProfile -File scripts/tools/beefcare-local-demo-seed-v1.ps1
pwsh -NoProfile -File scripts/tools/beefcare-local-demo-seed-v1.ps1 -Apply
```

See [`docs/local-demo-seed.md`](../../docs/local-demo-seed.md) for the concise
scenario list and prerequisites. Older FE-23-only draft helpers
(`beefcare-local-demo-seed.ps1`, `beefcare-local-demo-seed.config.example.json`,
`beefcare-local-demo-seed-actual.ps1`) were retired in favor of
`beefcare-local-demo-seed-v1.ps1`.
