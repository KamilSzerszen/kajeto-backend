# ADR-0011: Job status transitions

Status: accepted (2026-12-06; the rules shipped with the jobs PR, written down here)

## Context
A job moves through a lifecycle, and a tradesperson's real work is not a straight line: work is put on hold, finished jobs come back for fixes, cancelled jobs are revived.

## Decision
Only these moves are allowed; every other move is rejected with **409 Conflict** (Problem Details, type `conflict`):

| From | To |
|---|---|
| `PLANNED` | `IN_PROGRESS`, `CANCELLED` |
| `IN_PROGRESS` | `DONE`, `CANCELLED`, `PLANNED` (put on hold) |
| `DONE` | `IN_PROGRESS` (fixes after hand-over) |
| `CANCELLED` | `PLANNED` (restored) |

The rule lives in the domain (`JobStatus.canMoveTo`), the status is changed through its own endpoint (`POST /jobs/{id}/status`) with the `version`, and a `PUT` never changes it.

## Why 409 and not 422
The request is well-formed and valid on its own; it conflicts with the **current state** of the resource, which is exactly what 409 means. 422 would suggest the body is wrong. 409 is also what the client already handles for a stale `version`.

## Why `DONE -> IN_PROGRESS` is allowed
Fixes after hand-over are an everyday case. Forbidding the move would push the tradesperson to create a duplicate job, which would split the payments and the history in two.

## Consequences
- A finished job can be reopened, so "done" is not final; the "To collect" tile counts every job that is not `CANCELLED`, whatever its status.
- A new transition is a one-line change in `JobStatus` plus its test.
