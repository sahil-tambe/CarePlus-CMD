# CarePlus CMD — engineering review

## Scope and evidence
Reviewed Java source, PostgreSQL schema and seed, CLI workflows, Maven configuration and existing tests from the uploaded project. Implemented a hardening preview, not a complete commercial HMS. Scope deliberately limited to one clinic/branch. No UI work. Java 21 was available, but Maven, PostgreSQL and dependency downloads were unavailable. Full Maven build, database initialization, SQL execution, end-to-end login, PDF/QR generation and DB concurrency tests remain unverified. Do not use real patient data or accept real payments with this preview.

## Changes made
| Original issue | Change | Verification |
|---|---|---|
| Index on invoices before invoices table creation | Moved index after table; added admission FK for fresh schema | Source review only |
| Invalid bill amounts and excessive discount/waiver | Shared pure billing rules; reject invalid money, quantities, missing references, overpayments | 20 offline checks passed |
| Partial payment could not be settled later | Added transactional option 12, invoice row lock, audit entry and duplicate UPI reference index | Database test pending |
| Missing bill lookup/reprint | Option 13 loads existing outstanding bills by UHID and reprints by invoice number | Database/PDF test pending |
| Pharmacy manually priced, expired stock could be sold | Option 14 catalog; reject unavailable, expired or stale-price items during billing | Database test pending |
| CSV only exported 50 patients | Dedicated export query; admin confirmation, remove ABHA column, protect text cells from common formula injection | CSV test pending |
| Discharge searched only recent 50 patients | Direct patient ID lookup | Database test pending |
| Staff could access analytics/export, doctor queues not scoped | Explicit CLI checks and assigned doctor queue; single-branch guards | Authorization test pending |
| Default passwords printed and seed resets passwords | Explicit demo flag, block default password in normal mode; seed no longer resets existing passwords | Hash independently checked; runtime pending |
| Embedded DB credentials / UPI destination | Replaced local config with placeholders, environment overrides and blank UPI destination | Source review only |
| Random short invoice suffix | UUID suffix (still constrained unique in database) | Source review only |
| Appointment status race | Conditional SQL update rejects invalid current-state transitions | Concurrency test pending |
| IPD bill rounds seconds down | Ceiling of elapsed 24-hour days | Unit test pending |
| Local Makefile depended on one user's home folder | Maven-based Makefile; explicit Surefire plugin; destructive integration test opt-in | Maven build pending |
| Backup may block or leave failed dump | No password prompt, timeout, stderr handling, delete failed files | Backup/restore test pending |
| WhatsApp link contains sensitive billing data | Automatic link generation disabled until consent workflow exists | Source review only |

## Realistic business acceptance test matrix (run on synthetic data)
1. Fresh schema and seed execute without errors. Re-run seed and verify doctor/branch counts and unchanged passwords. Login/logout for every staff role; invalid credentials and forbidden commands rejected.
2. Register patient, duplicate warning, search by name/UHID/phone/ABHA, export more than 50 patients, confirm correct record and confidentiality. Check that invalid age, phone and missing data are rejected.
3. Book OPD appointment, verify default fee, duplicate slot and concurrent token allocation, check-in, consultation and completion. Try invalid status changes and another doctor's appointments.
4. Create INR 1000 bill, INR 50 discount, INR 100 waiver, INR 250 cash payment; confirm outstanding INR 600. Record INR 200 later, confirm INR 400 remains; pay final INR 400. Try INR 401 while INR 400 outstanding. Reprint and verify payment ledger, invoice balances and audit log. Concurrent payments must not exceed outstanding balance. Try duplicate UPI reference across invoices. A reference is not automated payment verification.
5. Bill a valid pharmacy batch, verify catalog price and quantity deduction, reject expired batch, insufficient stock and price changes. Concurrent last-unit sales: only one must succeed. A failed invoice must not deduct stock or create payment rows.
6. Admit a patient, prevent double occupancy and duplicate active admissions, reject inaccessible bed. Discharge and verify atomic invoice and bed release; simulate billing failure. Confirm clinical authorization before real discharge (not yet implemented).
7. Verify daily reconciliation, export permissions, PDF INR text and reprint, UPI amount only if configured for sandbox, no automatic third-party sharing. Test backup by restoring to an isolated test database and comparing records, not merely checking file creation.

## Remaining commercial work — release gates
- Clinical: OPD consultation record, prescriptions, allergies, vitals, signed doctor discharge authorization; no automatic treatment recommendations. Lab order/result approval, patient history and record amendments. Current IPD workflow is administrative, not a clinical discharge authorization system.
- Operations: user/doctor/fee master maintenance, patient amendments, staff onboarding/offboarding, unique staff credentials and password resets, rate limiting, full field-level permissions, audit all sensitive reads/changes/exports, role-specific menu visibility. Non-pharmacy fee tariffs remain manually entered; add appointment-linked invoices, approved service price list, refund/void and credit-note ledger, cash reconciliation and insurance/TPA workflows.
- Inventory: purchase orders, suppliers, goods receipts, stock movements, multi-batch product master, FEFO and returns, approved price updates and expiry reporting. Existing catalog is not a complete pharmacy inventory system.
- Security: secure password entry, access review, encryption at rest and in transit, protected output directories, encrypted backup/restore drill, retention and consent policy, secret management, tested migration and audit log integrity. Use a dedicated database role with least privilege; demo role owns the test DB only. Current local CLI/DB credentials are not a secure multi-user deployment architecture.
- Compliance: verify applicable Indian data protection and healthcare requirements with a qualified advisor; no ABDM/ABHA network integration is implemented. ABHA is a locally stored identifier, not verified identity. Do not advertise regulatory compliance. Real UPI reconciliation needs a merchant/payment-provider integration or controlled bank reconciliation. Review billing/tax applicability with the clinic's accountant.
- Rollout: fresh test DB first, full Maven test and concurrency test, integration and user acceptance testing using synthetic records, security assessment, clinic sign-off and monitored pilot before considering real patient data. Add UI only after the backend business rules are stable.

## Research references
- OWASP authorization: https://cheatsheetseries.owasp.org/cheatsheets/Authorization_Cheat_Sheet.html
- OWASP logging: https://cheatsheetseries.owasp.org/cheatsheets/Logging_Cheat_Sheet.html
- PostgreSQL backup and restore: https://www.postgresql.org/docs/current/backup-dump.html
- Government of India, ABDM consent and security review: https://www.pib.gov.in/PressReleasePage.aspx?PRID=2152537&lang=2&reg=48
