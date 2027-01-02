# Folio · Student Book Exchange

**[Open Folio](https://folio-73997.onrender.com/)** · [Database health](https://folio-73997.onrender.com/api/health) · [Public catalogue API](https://folio-73997.onrender.com/api/books)

[Repository](https://github.com/vistula-team-project-73997/student-book-exchange) · [Integration checks](https://github.com/vistula-team-project-73997/student-book-exchange/actions) · [Pull request](https://github.com/vistula-team-project-73997/student-book-exchange/pull/1) · [Defence exercises](docs/defence.md)

Students offer physical books for a giveaway or a swap. Search by title, author or subject, send an offer, agree on a public meeting place and record the handoff. A listing represents one copy. A proposed swap is described in the message. Folio tracks the listed copy only.

## Team and contributions

| Student | Scope | Evidence and status |
|---|---|---|
| [73997](https://github.com/vistula-team-project-73997) | Original application, exchange workflow, authentication, database, integration tests, deployment and documentation | [Initial implementation and verification](https://github.com/vistula-team-project-73997/student-book-exchange/pull/1) completed before the team formed |
| [Sylvain Mwanangu · 74169](https://github.com/vistula-team-project-74169) | Catalogue filtering by book condition, combined search, SQL parameters and regression tests | Assigned. [Sylvain’s pull requests](https://github.com/vistula-team-project-73997/student-book-exchange/pulls?q=is%3Apr+author%3Avistula-team-project-74169) will document his changes after review and testing. |

Codex assisted with implementation, debugging, testing, deployment, Git operations, documentation and a draft of the condition filter. The original pull request records individual development. Each team member is responsible for understanding and demonstrating their own contribution.

![Catalogue preview captured in a running local browser](docs/shelf.jpg)

## Try a complete exchange

1. Open two independent browser sessions, for example normal and private. Use **Sign in → Create an account** in each with different aliases. No lecturer credentials are needed. Use synthetic data and unique demo passwords.
2. As the first student, choose **List a book**. Enter a title, author, condition, subject and optional notes. The public shelf shows sample covers only when there are no available listings. These cards cannot receive requests.
3. In the second session select **Browse**, find the live book, open it and send a proposal. Only the two participants see the proposal.
4. Return to the first session and open **My desk**. Accept the request and propose a public place and time. The book disappears from the catalogue. Refresh the second desk to see the pickup instructions.
5. Either student can cancel a reservation to reopen the listing. After the physical transfer the owner selects **Confirm handoff**. The final state is Exchanged. Refresh to see changes from another session.

[Listing form](docs/listing.jpg) · [Owner dashboard](docs/desk.jpg)

## Run locally

Install Git and a JDK 21, set JAVA_HOME and make java available on PATH. The Maven wrapper downloads Maven and dependencies on first use. No Node installation or separate database is required for local use.

```sh
git clone https://github.com/vistula-team-project-73997/student-book-exchange.git
cd student-book-exchange
./mvnw clean verify
java -jar target/student-book-exchange-1.0.jar
```

On Windows PowerShell use ` .\mvnw.cmd clean verify` for the build. Open [localhost:8080](http://localhost:8080/). Stop with Ctrl+C. Restart from the same directory to reuse the H2 file in `data/`. Sessions are in memory so users sign in again after a restart. PORT overrides 8080.

For PostgreSQL create an empty dedicated database and provide DB_URL (for example `jdbc:postgresql://localhost:5432/folio`), DB_USER and DB_PASSWORD through the process environment. The database role must be able to create tables and indexes. [schema.sql](src/main/resources/schema.sql) runs on startup. Keep secrets outside Git.

## Architecture

```mermaid
flowchart LR
  Browser[HTML, CSS and JavaScript] -->|HTTPS + session cookie| Security[Spring Security]
  Security -->|Authenticated principal| API[Spring MVC and validation]
  API -->|Transactions and prepared SQL| JDBC[JdbcTemplate]
  JDBC --> PG[(PostgreSQL)]
  JDBC -. local alternative .-> H2[(H2 file)]
```

One Spring Boot server serves static files and JSON from the same origin. [Application.java](src/main/java/exchange/Application.java) configures BCrypt, form sign-in, session security and a content security policy. [Api.java](src/main/java/exchange/Api.java) checks ownership using the authenticated principal. [app.js](src/main/resources/static/app.js) renders escaped user input, filters the catalogue locally and refreshes the desk on demand.

```mermaid
erDiagram
  MEMBERS ||--o{ BOOKS : lists
  MEMBERS ||--o{ REQUESTS : sends
  BOOKS ||--o{ REQUESTS : receives
  MEMBERS {
    varchar handle PK
    varchar password_hash
  }
  BOOKS {
    bigint id PK
    varchar seller FK
    varchar title
    varchar state
  }
  REQUESTS {
    bigint id PK
    bigint book_id FK
    varchar reader FK
    varchar status
    varchar pickup
  }
```

### Why lock a book?

Two approvals could both observe an available copy. Every write that affects an existing copy first locks the same book with `SELECT ... FOR UPDATE` inside a transaction. The second approval waits, then reads the updated request status. The winner reserves the copy and declines other pending requests atomically. The losing approval receives HTTP 409. An exception rolls back all updates. Cancelling leaves previous declines in place. The desk uses a LEFT JOIN with the pending filter in the join condition so books with zero requests remain visible.

Owners can edit or remove available listings after resolving pending requests. Deletion cascades to associated history. Accepted and completed listings are protected. The database indexes support owner, reader and per-book lookups. [SQL exercises](docs/queries.sql) cover aggregate demand, conflict auditing and query plans.

## REST API

Paths below start with `/api`. Read the session first, retain its cookie and send its `csrf` value as the `X-CSRF-TOKEN` header for every write, including sign-in. Fetch a new token after sign-in or logout. Send JSON except for login. Successful writes have empty bodies.

| Method and path | Access and effect |
|---|---|
| GET /health | Public database probe returning `{"database":1}` |
| GET /session | Current handle or empty string, and CSRF token |
| POST /register | JSON username and password, 201 |
| POST /login | Form URL encoded username and password, 204 |
| POST /logout | End session, 204 |
| GET /books?q=java&subject=Computing | Public list of available copies, newest first. Both parameters optional |
| POST /books | Authenticated creation, 201 |
| PUT or DELETE /books/{id} | Owner replaces or removes an editable listing, 200 |
| GET /desk | Own books with pending counts and incoming or sent requests |
| POST /books/{id}/requests | Other student sends a message, 201 |
| PATCH /requests/{id} | Owner accepts, declines or completes. Reader withdraws a pending request. Either participant can cancel an accepted request |

Example requests in a signed-in browser developer console on the application origin

```js
const {csrf} = await fetch('/api/session').then(r=>r.json())
const write = (path, method, body) => fetch('/api/'+path, {
  method, headers: {'Content-Type':'application/json','X-CSRF-TOKEN':csrf},
  body: JSON.stringify(body)
}).then(r=>r.status)
await write('books','POST',{title:'Effective Java',author:'Joshua Bloch',
  subject:'Computing',quality:'Good',details:'Third edition'})
await fetch('/api/books?q=java').then(r=>r.json())
```

The second user can send `{"message":"Swap for my SQL book?"}` to the request endpoint. The owner can then PATCH the request with `{"action":"accept","pickup":"Library entrance, Friday 14:00"}`. Other actions are `decline`, `cancel` and `complete`.

Usernames allow 3–24 ASCII letters, digits or underscores and are stored lowercase. Passwords require 10–64 characters and at most 72 UTF-8 bytes. Title and author are required with limits of 100 and 80 characters. Subjects are Computing, Business, Science, Arts, Languages or Other. Condition is Like new, Good or Fair. Notes, offers and pickup instructions have limits of 400, 300 and 200 characters respectively.

Invalid data returns 400, failed authentication 401, denied access or missing CSRF 403, missing resources 404 and duplicate or stale actions 409.

## Verification and deployment

For a deployed test, run `.\docs\smoke.ps1 -Base https://folio-73997.onrender.com` in PowerShell 7. It creates two synthetic accounts and deletes the temporary listing after checking the reservation and cancellation workflow. The accounts remain in the database.

Run `./mvnw test` with a fresh test database. [ExchangeTest](src/test/java/exchange/ExchangeTest.java) launches a real server on a random port and uses separate cookie jars. It checks validation, session termination, CSRF, ownership, CRUD, search, duplicate requests, pickup privacy, cancellation and competing approvals. [CI](.github/workflows/test.yml) runs H2 then PostgreSQL 17. To run against a disposable PostgreSQL database locally set TEST_URL, TEST_USER and TEST_PASSWORD. Tests insert records and require a fresh database.

Deploy [render.yaml](render.yaml) as a Render Blueprint using the main branch. Select free plans for both resources. The Dockerfile builds on Java 21 and runs as an unprivileged user. The prod profile requires database settings and HTTPS cookies. The blueprint supplies DB_HOST, DB_NAME, DB_USER and DB_PASSWORD for the internal PostgreSQL database. Check /api/health, registration and a handoff after deploying. A sleeping web instance may need time to start.

**Hosting limit.** [Free Render PostgreSQL](https://render.com/docs/free) expires after 30 days. The initial database was provisioned on 27 December 2026 and is expected to expire on 26 January 2027. Before expiry, migrate to a continuing PostgreSQL instance if assessment is ongoing. Pause writes, export with pg_dump, restore into an empty database with pg_restore, verify row counts, then set DB_URL with TLS and replace DB_USER and DB_PASSWORD. Redeploy and verify existing accounts and listings. Restrict database access to the intended service. Do not rely on the web container filesystem for persistence.

This classroom application uses self-registration without identity verification or password recovery. Use aliases and public meeting locations. It lacks moderation, rate limiting and pagination for a campus-wide launch.
