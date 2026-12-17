# Testing-laptop deployment

The system is three Docker images, all tags of one Docker Hub repository,
`pichoudam/mini_pawnshop_v1`: `api-<version>`, `frontend-<version>` and
`db-<version>`. The testing laptop needs **only Docker** and the small files in
this folder. It pulls the images itself, so no source code, Java or Node is needed.

They run as **two independent stacks**:

| Stack | File | Compose project | Who changes it |
|---|---|---|---|
| App (API + UI) | `compose.yml` | `score-test` | anyone deploying: `start.ps1` / `start.sh` |
| Database | `compose.db.yml` | `score-test-db` | the DBA only: `db.ps1` / `db.sh` |

A deploy never touches the database:

- The database container is never recreated, re-pulled or restarted by `start.ps1`.
  It only creates it on the very first install and starts it if it is stopped.
- The database image is pinned by `DB_IMAGE_TAG` in `.env`, separate from `IMAGE_TAG`.
- The API **does not migrate the schema on start** (Liquibase is off). Schema
  changes are applied only by the DBA, with `db.ps1 -Action migrate` or a SQL script.
- The data volume `score-test_database` and the network are external: no
  `docker compose` command, not even `down -v`, can delete them.

## 1. On the build machine (this repo)

```powershell
docker login        # once, as the Docker Hub account that owns pichoudam/mini_pawnshop_v1
powershell -ExecutionPolicy Bypass -File docker\build-images.ps1 -Tag 1.0.0 -Push
```

This builds and pushes `pichoudam/mini_pawnshop_v1:api-1.0.0` and
`:frontend-1.0.0`. Use a new `-Tag` for every release. The database image is
**not** rebuilt per release: add `-IncludeDb` only when a new MariaDB server image
is needed (fresh installs, or a DBA-planned `upgrade-image`). The frontend repo is
expected next to this one (`..\Score-Management-System-Frontend`); pass
`-FrontendPath` otherwise. The first API build takes about 7 minutes. Add
`-NoBuild` to push images that are already built.

Give the testing laptop this folder **without** `images\`, `data\` and `.env`.
Needed: `compose.yml`, `compose.db.yml`, `.env.example`, `common.ps1`,
`start.ps1`, `update.ps1`, `db.ps1`, `sql\`, `open-firewall.ps1`, `export-data.ps1`, `import-data.ps1`
(Linux/macOS: `common.sh`, `start.sh`, `db.sh`). If the Docker Hub repository is private, also run `docker login` on
the laptop.

For a laptop without internet, add `-Export`. That also writes
`docker\deploy\images\score-images.tar`. Copy the tar along with the folder,
and `start.ps1` loads it instead of pulling.

## 2. On the testing laptop

Requirements: Docker Desktop (Windows/macOS) or Docker Engine + compose plugin
(Linux), with **at least 4 GB RAM** allocated to Docker.

Windows:

```powershell
powershell -ExecutionPolicy Bypass -File start.ps1          # load images, start, wait until healthy
# once, as Administrator, to allow access from other laptops:
powershell -ExecutionPolicy Bypass -File open-firewall.ps1
```

Docker Desktop usually already allows this. On first run Windows asks whether
to allow "Docker Desktop Backend" through the firewall; if you allowed it,
other laptops can connect without running anything. To check:
`Get-NetFirewallRule -DisplayName "Docker Desktop Backend" | Select Profile, Action`.
If another laptop still can't open `http://<IP>:9002/`, run the script above.

`open-firewall.ps1` opens TCP 9002 and 8443 for Private/Domain networks and
for the profile of the network the laptop is on now. Windows often marks
Wi-Fi as **Public**, and the script warns when it opens ports there. On a
shared network, switch the Wi-Fi to Private instead (Settings > Network &
internet).

Linux/macOS: `sh start.sh`

The first start creates `.env` with random database passwords. Check that
`IMAGE_TAG` in `.env` is the version that was pushed. On a first install (no
database volume yet) the start script creates the database, pins
`DB_IMAGE_TAG`, and starts the API once with migrations on to build the schema.
That takes a few minutes. Every later start leaves the database as it is.
Other actions: `start.ps1 -Action ps|logs|down|pull|load`
(`./start.sh ps|logs|down|pull|load`). `down` stops only the app; the database keeps running.

## 3. Open the app

| Where | URL |
|---|---|
| Testing laptop | `http://localhost:9002/` |
| Other laptops on the LAN | `http://<testing-laptop-IP>:9002/` |

Default login: `mifos` / `password`. Change it after the first login.

**Don't add `?baseApiUrl=…` to the URL.** The frontend proxies
`/fineract-provider` to the API itself, so the browser never talks to port 8443
and never sees its self-signed certificate.

If you see "cannot connect to server" and it goes away after you open
`https://localhost:8443/...` and accept the warning, you are on an old
`?baseApiUrl=https://localhost:8443/…` link (bookmark or address-bar
autocomplete). That form calls the API directly, and the browser silently blocks
it whenever it forgets the certificate exception (after a restart, cleared site
data, or a few days). Delete the bookmark/history entry and use the plain URL.

Port 8443 stays published only for direct API tools (Postman, curl `-k`).

## 4. Connect with DBeaver

New Connection > **MariaDB**. The passwords are in `.env` on the testing laptop.

| Field | Value |
|---|---|
| Host | `localhost` on the testing laptop, `<testing-laptop-IP>` from another PC |
| Port | `DB_PORT` from `.env` (default `3306`) |
| Database | `fineract_default` (app data); `fineract_tenants` is the tenant registry |
| Username / Password | `fineract` / `DB_PASSWORD` (or `root` / `DB_ROOT_PASSWORD` for admin) |

If DBeaver reports an SSL or public-key error, set `allowPublicKeyRetrieval=true`
and `useSSL=false` under Driver properties.

By default the database listens on `127.0.0.1` only, so DBeaver works only on
the testing laptop itself. To connect from another PC:

1. Set `DB_BIND_ADDRESS=0.0.0.0` in `.env` and run `db.ps1 -Action up` (this
   recreates only the database container; data is kept). `start.ps1` does not
   apply database settings.
2. As Administrator: `powershell -ExecutionPolicy Bypass -File open-firewall.ps1 -IncludeDb`

Both `fineract` and `root` can log in from any host. Open the database to the
LAN only on a trusted network, prefer the `fineract` user, and switch back to
`127.0.0.1` when you're done.

## 5. Copy data from another laptop (optional)

A new laptop starts with an empty database. To give it the same data as an
existing one:

1. On the source laptop (stack running): `powershell -ExecutionPolicy Bypass -File export-data.ps1`.
   This writes `data\fineract_default.sql`.
2. Copy that `data` folder next to `start.ps1` on the target laptop.
3. On the target laptop, run `start.ps1` once, then
   `powershell -ExecutionPolicy Bypass -File import-data.ps1` and type `YES`.
   It backs up first, imports, then migrates the imported data to this API version.

The import **replaces** everything in `fineract_default` on the target. App
logins become the source laptop's users and passwords. Only the app data is
copied: each laptop keeps its own `.env` and database passwords. A dump from an
older image version works, because `import-data.ps1` runs the migrations once.
The dump contains real customer data, so don't commit or share it.

## 6. Database administration (DBA only)

Every action that changes the database backs it up first to
`data\backups\db-<time>.sql` (both `fineract_tenants` and `fineract_default`).
Backups hold real customer data: keep them private.

```powershell
powershell -ExecutionPolicy Bypass -File db.ps1 -Action backup
powershell -ExecutionPolicy Bypass -File db.ps1 -Action migrate                 # apply the schema changes shipped in api-IMAGE_TAG
powershell -ExecutionPolicy Bypass -File db.ps1 -Action sql -File fix.sql      # run a reviewed SQL script (-Database to change db)
powershell -ExecutionPolicy Bypass -File db.ps1 -Action upgrade-image -Tag 1.1.0  # new MariaDB server image, data kept
powershell -ExecutionPolicy Bypass -File db.ps1 -Action up|stop|ps|logs
```

Linux/macOS: `./db.sh backup|migrate|up|stop|ps|logs`, `./db.sh sql fix.sql [db]`,
`./db.sh upgrade-image 1.1.0`.

**Releasing a version with database changes.** The API does not migrate on its own,
and a new API on an old schema fails on the screens that use the new columns. So the
release notes must say whether it has DB changes. `update.ps1` does the whole update:

```powershell
powershell -ExecutionPolicy Bypass -File update.ps1 -Tag <new version> -Sql <script.sql>   # -Sql is optional
```

By hand, or on Linux/macOS (`./start.sh`, `./db.sh`):

1. Run `start.ps1` once on the current version if `DB_IMAGE_TAG` in `.env` is empty.
2. Set `IMAGE_TAG=<new version>` in `.env`.
3. `start.ps1 -Action pull` (fetches the new images; nothing restarts).
4. DBA: `db.ps1 -Action migrate`. It backs up, starts the new API once with
   migrations on, then restarts it with migrations off.
5. If the release has a SQL script: `db.ps1 -Action sql -File <script.sql>`.

To roll back, run `start.ps1 -Action down`, restore the backup
(`db.ps1 -Action sql -File data\backups\db-<time>.sql -Database mysql`), set `IMAGE_TAG`
back and run `start.ps1`. Everything entered after the backup is lost. Reverting the
image alone does not undo a migration.

## 7. Release 1.0.16 (has database changes)

1. Copy the files from the release zip into the existing deploy folder and replace the
   old ones. Keep `.env` and `data\`: the zip does not contain them.
2. Run this and type `YES`. The app is offline until it finishes.

   ```powershell
   powershell -ExecutionPolicy Bypass -File update.ps1 -Tag 1.0.16 -Sql sql\1.0.16-insert-code-values.sql
   ```

3. Check that clients, loans, transactions and users are the same before and after, then
   open a loan in the app.
4. If there is no `Admin` user, create one in the app with the `Admin` role.

Migrations: 0055 moves collateral types to the "Collateral Type" code, 0056 adds business
type and sub-business type to loans, 0057 makes loan purpose free text and drops the loan
purpose filter from the Jasper reports. The SQL script adds the collateral, business and
sub-business types and the `Admin` role where they are missing. No users are added.

## 8. Release 1.0.17 (no database changes of its own)

Clients are always individuals: the Legal Form box is gone from create client, edit client,
onboarding and bulk import, and the API rejects new entity clients. Existing entity clients
can still be opened and edited.

Copy the files from the release zip into the existing deploy folder as in section 7, then run
the command for the version the PC has now (`IMAGE_TAG` in `.env`):

```powershell
# from 1.0.16
powershell -ExecutionPolicy Bypass -File update.ps1 -Tag 1.0.17
# from 1.0.15 or older: also adds the 1.0.16 reference data
powershell -ExecutionPolicy Bypass -File update.ps1 -Tag 1.0.17 -Sql sql\1.0.16-insert-code-values.sql
```

## Notes

- **Data** lives in the Docker volumes `score-test_database` and
  `score-test_documents`. `start.ps1 -Action down` keeps both.
  The database volume is external, so nothing in compose deletes it. `docker compose down -v`
  still deletes `score-test_documents` (uploaded files).
- **Moving from the old single-stack layout** is automatic: the first `start.ps1`
  run removes the old `score-test-db-1` container (not its data), pins
  `DB_IMAGE_TAG` to the image it ran, and starts the database as `score-test-db`
  on the same data volume.
- **Passwords:** set them in `.env` before the first start if you want specific
  ones. Changing `DB_PASSWORD` after the first start breaks the API.
- **Ports:** change `WEB_PORT` / `API_PORT` in `.env` if 9002 or 8443 are taken,
  and set `BIND_ADDRESS=127.0.0.1` to keep the stack off the LAN.
- **Security:** traffic to port 9002 is plain HTTP and logins use Basic auth, so
  use this only on a trusted network.
- **Updating:** on the build machine, run `build-images.ps1 -Tag <new version> -Push`.
  On the laptop, set `IMAGE_TAG=<new version>` in `.env` and run `start.ps1`.
  The start script pulls the new API and UI images and recreates only those
  containers. The database is not touched, and no migrations run. If the release
  has database changes, follow section 6. If you re-pushed the same tag, run
  `start.ps1 -Action pull` first.
