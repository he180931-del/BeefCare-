# BeefCare demo seed handoff

## Current checkpoint

The deployable demo seed is implemented through a one-shot Spring runner. It is disabled by default and writes to the selected demo database only when explicitly enabled.

The current scenario contains:

- 150 ACTIVE cattle in the main demo farm
- 12 historical EXITED cattle
- Herd entry, QR tags, pens, growth and BCS history
- Vaccination schedules and vaccination records
- Health cases, treatments and meat withdrawal periods
- Estrus, breeding, pregnancy, calving and calf registration records
- One live calf waiting for registration
- Feed catalogue, 36 receipts, ration versions, 375 feeding records, stock adjustment and low-stock data
- Sale, cull, death and other exit vouchers

The seed ledger currently reaches `FEED_HISTORY`. Dashboard and general reminder reconciliation still need runtime validation before the scenario is considered fully ready for review deployment.

## How to run the seed

Run the backend once against the chosen demo database with these environment values:

```text
DEMO_SEED_ENABLED=true
DEMO_SEED_ENVIRONMENT=demo
DEMO_SEED_COMMAND=APPLY
DEMO_SEED_OWNER_EMAIL=owner@beefcare.test
DEMO_SEED_AS_OF=2026-11-29
DEMO_SEED_EXIT_AFTER_RUN=true
```

After the one-shot process finishes, disable `DEMO_SEED_ENABLED` before restarting the long-running web service. `VALIDATE` checks the ledger-owned farm and source counts. `RESET` is intentionally unsupported and fails without deleting rows. Use a fresh demo database for a new scenario run.

## Verification completed

The focused H2 scenario test passes 2/2. It checks source chains, 150 ACTIVE cattle, 12 EXITED cattle, reproduction links, feed movement counts, stock non-negativity, ration dates, low-stock data, missed feeding reminders and correction or void revisions. Backend compilation passes with the webapp and external integrations excluded from the compile check.

PostgreSQL, API and UI readback have not been run because Docker was unavailable during implementation. The deploy owner must run the one-shot seed against an isolated demo database and verify the main dashboard, reports, reminders, permissions and farm workspace through the deployed application.

## Remaining work for the next owner

1. Finish dashboard and report readback from the deployed database.
2. Run reminder reconciliation and verify reminder states through the application.
3. Verify Owner, Manager and Technician permissions and tenant isolation.
4. Run PostgreSQL, API and UI smoke checks.
5. Add the remaining platform accounts and support or finance fixtures if they are needed for the review script.

## Seed files

- `backend/src/main/java/vn/edu/fpt/beefcare/service/DemoSeedRunner.java`
- `backend/src/main/java/vn/edu/fpt/beefcare/service/ScenarioSeedService.java`
- `backend/src/main/java/vn/edu/fpt/beefcare/service/ScenarioReproductionSeed.java`
- `backend/src/main/java/vn/edu/fpt/beefcare/service/ScenarioExitHistorySeed.java`
- `backend/src/main/java/vn/edu/fpt/beefcare/service/ScenarioFeedSeed.java`
- `backend/src/test/java/vn/edu/fpt/beefcare/service/ScenarioSeedServiceTest.java`
- `docs/demo-seed.md`
