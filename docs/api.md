# API reference (stage 1)

All endpoints need a bearer token with role `OWNER` and go through the gateway (`http://localhost:8080`). Interactive docs: Swagger UI at http://localhost:8081/swagger-ui/index.html. A runnable scenario is in [`http/etap1.http`](../http/etap1.http).

**Clients** (`/api/v1/clients`, role `OWNER`, through the gateway):

| Method | Path | What |
|---|---|---|
| `POST` | `/api/v1/clients` | add a client (optional client-generated `id` for offline apps) |
| `GET` | `/api/v1/clients/{id}` | read one |
| `PUT` | `/api/v1/clients/{id}` | replace; must carry the `version` you last saw |
| `DELETE` | `/api/v1/clients/{id}` | soft delete |
| `GET` | `/api/v1/clients?q=&page=&size=&sort=` | search by name or phone, paged (`size` ≤ 100), sort by `name`, `createdAt`, `updatedAt` |

Rules worth knowing:
- **Data isolation.** Every row has an `owner_id` (the `sub` of the token). A tradesperson sees, changes and deletes only their own clients; someone else's client answers **404**, the same as a missing one, so the API never reveals that an id exists. See [ADR-0008](adr/0008-multi-tenancy.md).
- **409 on a stale `version`** (optimistic locking): two devices editing the same client cannot silently overwrite each other.
- **Soft delete:** a deleted client disappears from the API (404, not in lists) but the row stays, which offline synchronization needs.
- Phone numbers: 9 digits with an optional `+48`, spaces and hyphens allowed, stored as `+48XXXXXXXXX`.
- Errors are RFC 7807 Problem Details; validation errors (400) list the failing fields.

**Jobs** (`/api/v1/jobs`, role `OWNER`, through the gateway):

| Method | Path | What |
|---|---|---|
| `POST` | `/api/v1/jobs` | add a job for one of your clients (starts as `PLANNED`; optional client-generated `id`) |
| `GET` | `/api/v1/jobs/{id}` | read one, with `clientName`, `paidTotal`, `toPay` and `overpaid` |
| `PUT` | `/api/v1/jobs/{id}` | replace the editable fields (not the status); must carry the `version` you last saw |
| `POST` | `/api/v1/jobs/{id}/status` | change the status (`{"status": "...", "version": n}`) |
| `DELETE` | `/api/v1/jobs/{id}` | soft delete |
| `GET` | `/api/v1/jobs?status=&q=&page=&size=&sort=` | filter by status, search by job title or client name, paged (`size` ≤ 100), sort by `createdAt` (default, newest first), `title`, `status`, `plannedStart`, `plannedEnd`, `updatedAt` |

Status transitions (anything else is a **409**):

| From | To |
|---|---|
| `PLANNED` | `IN_PROGRESS`, `CANCELLED` |
| `IN_PROGRESS` | `DONE`, `CANCELLED`, `PLANNED` (put on hold) |
| `DONE` | `IN_PROGRESS` (fixes after hand-over) |
| `CANCELLED` | `PLANNED` (restored) |

Rules worth knowing:
- The client of a job must be one of **your** clients; someone else's client answers 404, like everywhere. A client that still has jobs cannot be deleted (409).
- Amounts are PLN with two decimals: `agreedPrice` (default `0.00`) and `deposit` (default `0.00`, never above the price). The deposit counts as a payment: `paidTotal = deposit + payments`, `toPay = max(0, agreedPrice - paidTotal)`; an overpayment shows `toPay = 0.00` and the surplus in `overpaid` (never a negative amount). See [ADR-0012](adr/0012-payments-and-overpayment.md).
- **Deleting a job deletes its payments and shopping items too** (all soft, in one transaction), so nothing is left orphaned: the "in the shop" list and "To collect" never show leftovers of a deleted job. There is no undo in the API.
- An empty `address` is filled from the client's address **at that moment** (a copy: changing the client's address later does not rewrite old jobs). `plannedStart` must not be after `plannedEnd`.

**Payments** (role `OWNER`, through the gateway):

| Method | Path | What |
|---|---|---|
| `POST` | `/api/v1/jobs/{jobId}/payments` | add a payment (`amount` > 0, optional `paidOn` = today by default, not in the future, `kind` `ADVANCE`/`PAYMENT`, optional client-generated `id`) |
| `GET` | `/api/v1/jobs/{jobId}/payments` | the job's payments, oldest first |
| `GET` | `/api/v1/payments/{id}` | read one |
| `PUT` | `/api/v1/payments/{id}` | replace; must carry the `version` you last saw (the job cannot change) |
| `DELETE` | `/api/v1/payments/{id}` | soft delete |
| `GET` | `/api/v1/payments/summary` | **"To collect"**: `toCollect` (what is still owed on jobs that are not cancelled) and `clientsCount` |

Payments follow the same rules as everything else: a payment of someone else, or one for someone else's job, answers **404**; a stale `version` answers **409**; deleting is soft. Every payment row carries its own `owner_id`, so no query needs a join to know whose money it is. The sums are computed by the database, not in a Java loop.

**Shopping lists** (role `OWNER`, through the gateway):

| Method | Path | What |
|---|---|---|
| `POST` | `/api/v1/shopping-items` | add an item (`name`; optional `quantity` > 0, `unit`, `store` as plain text, `jobId`, client-generated `id`); a new item is never bought |
| `GET` | `/api/v1/jobs/{jobId}/shopping-items` | the list of one job, not bought first |
| `GET` | `/api/v1/shopping-items?store=&page=&size=&sort=` | **"in the shop"**: everything not bought yet over all jobs, optional store filter (whole name, any case), paged (`size` ≤ 100), sort by `store`+`name` (default), `name`, `store`, `createdAt`, `updatedAt` |
| `GET` | `/api/v1/shopping-items/{id}` | read one |
| `PUT` | `/api/v1/shopping-items/{id}` | replace the fields (and the job, or detach it); must carry the `version` |
| `PATCH` | `/api/v1/shopping-items/{id}` | tick off or put back: `{"bought": true, "version": n}` |
| `DELETE` | `/api/v1/shopping-items/{id}` | **soft** delete (offline synchronization must learn what disappeared) |

The job is optional, but if given it must be yours (someone else's job answers 404). The store is just text; suggestions of known stores are the app's job. Same rules as everywhere: 404 for other people's data, 409 on a stale `version`.
