# BeefCare demo seed handoff

## Current checkpoint

The deployable demo seed is a one-shot Spring runner. It is disabled by default and writes to the selected demo database only when explicitly enabled. Everything it creates reads like a farm in real use: Vietnamese names, the code formats the application issues (`BC-000001`, `PN-2026-0001`, `PX-2026-0001`, `PNK-2026-0001`, `ĐCK-2026-0001`, `HC-0001`, `QR-<farm>-000001`, `RC-26-000123`) and code sequences that continue after the seeded codes.

The scenario contains:

- **Trang trại bò Ba Vì** (Ba Vì, Hà Nội), the main farm: 150 ACTIVE cattle and 12 historical EXITED cattle (`BC-000001`…`BC-000162`), five pens (`VB-A`, `VB-B`, `SS-A`, `BE-01`, `BT-01`), entry vouchers with sellers, QR tags, growth and BCS history, vaccination schedules (about ten doses overdue on as-of), health cases and treatments, estrus/breeding/pregnancy/calving with one calf waiting for registration, feed catalogue `TA-10`…`TA-12`, 36 feed receipts, ration `KP-01`, 367 feeding records, a stock adjustment and low stock, 12 confirmed exit vouchers, and 47 voucher payments/collections with some debts left open.
- Five smaller farms: **Lương Sơn** (Phú Thọ) and **Trảng Bom** (Đồng Nai), where the demo Owner is Manager and Technician; **Đức Trọng** (Lâm Đồng), owned by the demo Owner and expired; **Mộc Châu** (Sơn La), expired; **Cam Lộ** (Quảng Trị), newly registered and waiting for its first payment.
- Thirteen named accounts sharing one password (see "Accounts").
- FE-19 history: two published price versions, eight paid service periods with SePay evidence and receipts, one lapsed request, one pending request, two bank transfers for the Platform Manager to reconcile, and the renewal, expiry, payment and reconciliation notices the jobs send.

Service status on as-of 29/11/2026: Ba Vì ACTIVE until 23/12/2026 and Lương Sơn until 22/01/2027 (both inside the 90-day renewal window), Trảng Bom ACTIVE after a late renewal on 11/11/2026, Đức Trọng EXPIRED on 24/10, Mộc Châu EXPIRED on 19/11, Cam Lộ PENDING_PAYMENT.

## How to run the seed

Run the backend once against the chosen demo database with these environment values:

```text
DEMO_SEED_ENABLED=true
DEMO_SEED_ENVIRONMENT=demo
DEMO_SEED_COMMAND=APPLY
DEMO_SEED_ACCOUNT_PASSWORD=<shared password of the review accounts>
DEMO_SEED_AS_OF=2026-11-29
DEMO_SEED_EXIT_AFTER_RUN=true
```

After the one-shot process finishes, disable `DEMO_SEED_ENABLED` before restarting the long-running web service. `VALIDATE` checks the scenario. `RESET` is intentionally unsupported and fails without deleting rows. Use a fresh demo database for a new scenario run. Set `DEMO_SEED_AS_OF` to the deploy day: weights, service periods and notices are dated relative to it.

The runner runs after every other `ApplicationRunner`, so a fresh database is seeded in one run. The scenario is recognised by its fixed cattle codes and by farm, so `APPLY`/`VALIDATE` still pass after reviewers have worked in the application.

Then, with the web service running, record the activity that goes through the real API (announcements, support tickets with CS handling and internal requests to the PM and SA, platform finance records and a report snapshot; the application writes the matching notifications and audit):

```text
BEEFCARE_REVIEW_PASSWORD=<same shared password> node scripts/tools/beefcare-review-activity.mjs https://<backend-host>
```

Each part of the script is skipped when its data exists, so it can be run again after an interruption.

### Accounts

With `DEMO_SEED_ACCOUNT_PASSWORD` set (8–128 characters, GBR-02), APPLY creates these accounts, all ACTIVE, e-mail verified, terms accepted, signing in with that one password. Only its bcrypt hash is stored; the password is given to the review team by the release owner and is never written in the repository. An existing account is left unchanged, so a rerun never resets a password.

| Role | Name | E-mail | Farms |
|---|---|---|---|
| Owner | Nguyễn Văn Hùng | nguyenvanhung@gmail.com | Owner of Ba Vì and Đức Trọng, Manager of Lương Sơn, Technician of Trảng Bom |
| Manager | Trần Thị Lan | tranthilan@gmail.com | Ba Vì |
| Manager | Lê Minh Khoa | leminhkhoa@gmail.com | Ba Vì |
| Technician | Hoàng Văn Nam | hoangvannam@gmail.com | Ba Vì |
| Technician | Vũ Thị Hoa | vuthihoa@gmail.com | Ba Vì |
| Technician | Đặng Quốc Bảo | dangquocbao@gmail.com | Ba Vì |
| Owner | Phạm Thị Thu | phamthithu@gmail.com | Lương Sơn, Cam Lộ |
| Owner | Trịnh Văn Long | trinhvanlong@gmail.com | Trảng Bom, Mộc Châu |
| Customer Support (CS) | Bùi Thị Mai | buithimai@gmail.com | – |
| Platform Manager (PM) | Đỗ Thanh Sơn | dothanhson@gmail.com | – |
| System Admin (SA) | Ngô Quang Huy | ngoquanghuy@gmail.com | – |

These are plain Gmail addresses built from common Vietnamese names, so they very likely belong to real people the team does not know. The seed sends no mail, but an invitation, farm announcement or password reset sent to them from a deployment with real e-mail delivery reaches those strangers' mailboxes. Do not trigger mail to these accounts on a deployment with Resend/SMTP; use Mailpit or the mock e-mail adapter for flows that send mail.

The acceptance accounts `owner/cs/pm/sa@beefcare.test` and "BeefCare Production Test Farm" come from the changelog `20261121000200_system_test_accounts.xml`, not from the seed, and are left as they are. In the local review database of 30/11/2026 they were renamed by hand (Võ Văn Thắng with Trang trại bò Hòa Vang, Lê Thị Hằng, Đinh Công Minh, Hồ Thị Ngọc) and given the shared password; that change is not part of the seed.

`DEMO_SEED_OWNER_EMAIL` defaults to the named Owner. Without `DEMO_SEED_ACCOUNT_PASSWORD` no named account, extra farm or FE-19 history is created and the Owner must already exist.

### Running locally without the local accounts

The `local` profile always runs `LocalDevelopmentSeeder`, which recreates the "Local …" accounts and farms. For a review database without them, run with profiles `dev,review`, where `review` is a copy of `application-local.yml` passed with `--spring.config.additional-location`; no other bean depends on `local`. A frontend on another port than 5173 needs its origin in `BEEFCARE_CORS_ORIGINS`.

## Verification completed (30/11/2026)

- H2: `mvnw -q '-P!webapp' '-Dtest=ScenarioSeedServiceTest' '-Dspring.profiles.active=test' test` passes 2/2 (`-P!webapp` keeps Maven from running `npm install`). It covers the herd, reproduction, exit and feed chains, the code formats and sequences (`BC-000163` is the next cattle code), named accounts and roles, the six service states, eight receipts, the late renewal, pending and unmatched evidence, notices, payments and the one-time payment upgrade of an older ledger. `FarmDashboardServiceUnitTest` 6/6, `FarmDashboardBulkIT` 1/1 and `FarmReportIndicatorsIT` 11/11 pass; frontend `tests/unit/farm-overview` 81/81 and `tsc --noEmit` pass.
- PostgreSQL 16.15, profiles `dev,review`, fresh database `beefcare_demo_seed_r8`: APPLY succeeds in one run; the activity script runs through in one run and, run again, skips what exists. All 15 accounts sign in with the shared password and see their farms with the right role and service status.
- UI crawl (Playwright as an evidence tool) for Owner, Technician, CS, PM and SA: farm announcements, subscription and payment history, support tickets, personal notices, internal requests, PM reconciliation, receipts, platform finance and audit are filled. Remaining empty states are expected: reproduction indicators that need several calvings, today's feeding log after as-of, the SA notice page (the application sends SA no notice for internal requests).
- Earlier checks on the same scenario (29/11/2026): reminder reconciliation job, tenant isolation 80/80, role matrix 55/55, dashboard and RPT-01…RPT-07 readback.

## Known gaps

1. A REM-03/REM-09 reminder links to `/herd-entry/<entry line id>`, which the entry voucher page (addressed by voucher code) cannot open; the reminder target carries no voucher code. Fixing it needs the backend to send the code. The cash-flow links and the death-voucher reminder link now use the voucher code.
2. Dates follow `DEMO_SEED_AS_OF`; a few days later "today" views (feeding log, RPT-07 ending today, renewal countdowns) drift.
3. The draft calf row (A02) of "Cần chú ý hôm nay" shows "–" for the pen: the calf has no cattle record yet.

## Seed files

- `backend/src/main/java/vn/edu/fpt/beefcare/service/DemoSeedRunner.java`
- `backend/src/main/java/vn/edu/fpt/beefcare/service/ScenarioSeedService.java`
- `backend/src/main/java/vn/edu/fpt/beefcare/service/ScenarioNames.java` (names, code formats, sequences)
- `backend/src/main/java/vn/edu/fpt/beefcare/service/ScenarioAccountSeed.java`
- `backend/src/main/java/vn/edu/fpt/beefcare/service/ScenarioExtraFarmsSeed.java`
- `backend/src/main/java/vn/edu/fpt/beefcare/service/ScenarioSubscriptionSeed.java`
- `backend/src/main/java/vn/edu/fpt/beefcare/service/ScenarioReproductionSeed.java`
- `backend/src/main/java/vn/edu/fpt/beefcare/service/ScenarioExitHistorySeed.java`
- `backend/src/main/java/vn/edu/fpt/beefcare/service/ScenarioFeedSeed.java`
- `backend/src/main/java/vn/edu/fpt/beefcare/service/ScenarioPaymentSeed.java`
- `backend/src/main/java/vn/edu/fpt/beefcare/service/FarmDashboardService.java` (pen of attention rows)
- `backend/src/test/java/vn/edu/fpt/beefcare/service/ScenarioSeedServiceTest.java`
- `scripts/tools/beefcare-review-activity.mjs`
- `docs/demo-seed.md`
