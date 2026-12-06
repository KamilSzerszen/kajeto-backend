# ADR-0012: Payments, "to pay" and overpayment

Status: accepted (2026-12-06)

## Context
A job has an agreed price, an optional deposit (a field of the job, set when the deal is made) and any number of payments received later. The app shows how much is still owed per job and, on the home screen, a "To collect" total.

## Decision
- `paidTotal = deposit + sum(payments)`. A payment's kind (`ADVANCE` / `PAYMENT`) is only a label; both count the same. The `deposit` field is "what was agreed at the start", payments are "money that arrived since". Entering the same advance in both places counts it twice, and the API documentation says so.
- `toPay = max(0, agreedPrice - paidTotal)`. **An overpayment never produces a negative amount**: `toPay` is `0.00` and a separate field `overpaid = max(0, paidTotal - agreedPrice)` carries the surplus.
- "To collect" = sum of `toPay` over jobs that are not `CANCELLED` and not deleted, plus the number of distinct clients with `toPay > 0`. A job that is paid up or overpaid adds nothing, so one overpaid job can never hide what another client owes.
- The sum of payments of a job is computed by the database (`@Formula` subquery, one query for a whole page of jobs); "To collect" is one SQL statement. Nothing is summed in a Java loop.
- A payment has its **own `owner_id`**, although it belongs to a job. Every payment query starts with the owner and needs no join to the job, so a mistake in a join can never expose someone else's money.
- A payment cannot move to another job (delete and add again), its amount must be greater than zero, and its date must not be in the future ("today" is the day in Poland).

- Deleting a job soft-deletes its payments and shopping items in the same transaction (one owner-scoped `UPDATE` per table that also bumps `version` and `updated_at`, so synchronization notices). Migration `V6` does the same for rows left behind by older deletions. A database `ON DELETE CASCADE` would not fire, because deletion is a soft `UPDATE`.

## Alternatives considered
- **A signed `toPay`** (negative when overpaid): simpler, but a negative "to pay" leaks into totals and UI by accident. Rejected.
- **A payment of kind `ADVANCE` replaces the job's `deposit`**: a bigger change of the model of PR #18 for little gain. Rejected for now.

## Consequences
- The JSON of a job gained `overpaid`; `toPay` is never negative.
- Deleting a payment is a soft delete and takes its amount out of every total immediately.
