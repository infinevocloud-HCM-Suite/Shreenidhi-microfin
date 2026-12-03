# Azure and CI/CD

> Base doc copied from the **System Review** page, tab "Azure and CI/CD" (https://claude.ai/artifact/GgYKwim7TMeWqZ2mxmpJ1b, Version 1796099552-384a, read 2026-12-02).
> Figures were checked against the legacy code on 30 Nov 2026. Change this file only through `/docs-sync` or an approved spec.

## Azure hosting and automatic releases

| Measure | Today → target | Note |
|---|---|---|
| Releases | By hand→Automatic | a named person approves production |
| Azure environments | 0→2 | UAT and production; local development unchanged |
| Backups | Manual→Daily | kept 35 days; restore to any minute |
| Roll back a release | Runbook→Minutes | start the previous container image again |
| Secrets | In git→Key Vault | none in code or in GitHub |
| Alerts | None→On | system down, errors, slow pages, database full |
| Effort | ~26 days | T-28 about 17, T-30 about 9; files move (T-29) is extra |

### How the parts fit _(production; UAT is a smaller copy)_

**Users**

- **Office staff**: web browser
- **Field agents**: Android app

**Front door**

- **Azure Front Door with firewall**: HTTPS only; blocks common attacks; one entry point for web and API

**Application**

- **Static Web Apps**: the web screens (React build)
- **Container Apps**: the backend API, running as a Docker container (Spring Boot, Java 17)
- **Container Registry**: keeps every built backend image, labelled by version

**Data, private network**

- **MySQL Flexible Server**: one server, three schemas; not reachable from the internet
- **Blob Storage**: customer documents, private (after T-29)
- **Key Vault**: passwords and keys

**Watching**

- **Application Insights**: errors, slow APIs, logs, alert emails
- **Cost budget alert**: email when the monthly spend passes a limit

**Stays outside Azure**

- **GitHub**: code and the release pipeline
- **Brevo**: email sending
- **Cloudinary**: documents, until T-29 is done

### Where each part runs _(today → Azure, with starting sizes)_

| Part | Today | On Azure | UAT | Production | Notes |
| --- | --- | --- | --- | --- | --- |
| Backend API | Jar started by hand on a server | Azure Container Apps. The jar is packed into a Docker image and runs as a container | 1 container: 1 CPU, 2 GB memory | 1 container: 1 CPU, 2 GB memory; a second can be added | Azure restarts it if it fails. Scheduled jobs need a lock first (T-00) |
| Container images | None | Azure Container Registry, Basic. One registry for both environments | Shared | Shared | The image tested in UAT is the same one that goes to production |
| Web frontend | Built files served from the company server | Static Web Apps | Free plan | Standard plan | HTTPS and custom address included. Needs one small routing file in the frontend repository |
| Android app | Capacitor app that calls the same API | No hosting change. Built by the pipeline | UAT build | Signed release build | Only the API address changes |
| Database | MySQL server; manual `mysqldump` backups | Azure Database for MySQL, Flexible Server. One server per environment, holding `sn_core`, `sn_business`, `sn_group` | Burstable B1ms; backups kept 7 days | General Purpose, 2 cores; backups kept 35 days, with a copy in South India | Restore to any minute in the backup period. Standby in a second zone is optional |
| Uploaded files | Cloudinary (a third party) | Blob Storage, private container; viewing through links that expire | Local copies only | Copies in two regions; deleted files recoverable for 30 days | Needs T-29. Cloudinary stays until then |
| Secrets | Property files in git; JWT key written in code | Key Vault, read by the app through its own Azure identity | Own vault | Own vault | No secret in code or GitHub. Every current secret is changed on move day (T-00) |
| Email | Brevo | Keep Brevo; its key moves to Key Vault | Same | Same |  |
| Scheduled jobs | 5 jobs inside the app, no lock | Stay inside the backend container | On | On | Needs the job lock (T-00), because two containers overlap during a release |
| Monitoring | Server log files | Application Insights and Log Analytics; alert emails | Logs kept 30 days | Logs kept 90 days; alerts on down, errors, slow APIs, database space | The monitoring agent is added in the Docker file, not in the code; the health check (T-00) makes it reliable |
| Network | Public server | HTTPS only. Database and files on a private network | No firewall service | Front Door Standard with web firewall | The backend accepts traffic only through Front Door |
| Set-up of servers | By hand | Templates (Bicep) kept in a new repository | Same templates | Same templates | UAT and production cannot drift apart; a rebuild takes hours, not days |
| Access to Azure | Not known | Named accounts with two-step login | Developers can change | Developers can only view; changes go through the pipeline | The pipeline has its own identity, limited to one environment |
| Region | Not known | Central India; backup copies in South India |  |  | Customer data stays in India |

### Every Azure resource _(names are proposals; one row per resource)_

| Group | Resource | Azure type | Name | Where | What it is for |
| --- | --- | --- | --- | --- | --- |
| Shared | Resource group | Resource group | `rg-sn-shared` | One, shared | Holds what both environments use |
| Shared | Image store | Container Registry (Basic) | `shreenidhiacr` | One, shared | Keeps every backend Docker image, labelled by commit |
| Shared | Pipeline identity | Managed identity with GitHub sign-in | `id-sn-github-uat`, `id-sn-github-prod` | Both | Lets GitHub Actions deploy without a stored password; each can touch only its own environment |
| Environment | Resource group | Resource group | `rg-sn-uat`, `rg-sn-prod` | Both | One folder per environment, so access and cost are separate |
| Network | Private network | Virtual network | `vnet-sn-uat`, `vnet-sn-prod` | Both | Keeps the database and files off the internet |
| Network | Container subnet | Subnet | `snet-apps` | Both | Where the backend container runs |
| Network | Database subnet | Subnet, reserved for MySQL | `snet-mysql` | Both | Where the database sits |
| Network | Private links subnet | Subnet | `snet-private` | Both | Private doors to storage and Key Vault |
| Network | Private name lookups | Private DNS zones (MySQL, Blob, Key Vault) | 3 zones | Both | Lets the backend find the private database, storage and vault by name |
| Network | Private doors | Private endpoints | `pe-sn-blob-*`, `pe-sn-kv-*` | Both | Private connection from the network to storage and Key Vault |
| Backend | Container environment | Container Apps environment | `cae-sn-uat`, `cae-sn-prod` | Both | The managed place where containers run; joined to the private network |
| Backend | Backend container | Container App | `ca-sn-api-uat`, `ca-sn-api-prod` | Both | The Spring Boot API. 1 CPU, 2 GB, HTTPS, health check, restarts by itself |
| Backend | App identity | Managed identity | `id-sn-app-uat`, `id-sn-app-prod` | Both | How the container reads Key Vault, pulls its image and reaches storage, with no password |
| Frontend | Web screens | Static Web App | `swa-sn-web-uat`, `swa-sn-web-prod` | Both | Serves the React build over HTTPS. Free plan in UAT, Standard in production |
| Data | Database server | Azure Database for MySQL, Flexible Server | `mysql-sn-uat`, `mysql-sn-prod` | Both | One server per environment. Automatic backups |
| Data | Schemas | Databases on that server | `sn_core`, `sn_business`, `sn_group` | Both | Today it is one schema; the three come with the target design |
| Data | Standby database | Zone-redundant standby | part of `mysql-sn-prod` |  **[Optional]**  Production only | Takes over by itself if the main database fails |
| Data | File storage | Storage account | `stsndocsuat`, `stsndocsprod` | Both | Customer documents (after T-29) |
| Data | Document container | Blob container, private | `loan-docs` | Both | The folder inside the storage account. This is a storage container, not a Docker container |
| Security | Secret store | Key Vault | `kv-sn-uat`, `kv-sn-prod` | Both | Database password, JWT key, Brevo key, Cloudinary keys |
| Security | Entry point | Front Door (Standard) | `afd-sn-prod` | Production only | One HTTPS entry for web and API, with the custom addresses |
| Security | Web firewall | Front Door firewall policy | `waf-sn-prod` | Production only | Blocks common attacks and too many requests from one place |
| Security | Staff route to the database | VPN gateway, or Bastion with a small jump server | `vpn-sn-prod` |  **[Optional]**  Production only | For read-only checks on the private database |
| Monitoring | Log store | Log Analytics workspace | `log-sn-uat`, `log-sn-prod` | Both | Container and database logs. 30 days in UAT, 90 in production |
| Monitoring | App monitoring | Application Insights | `appi-sn-uat`, `appi-sn-prod` | Both | Errors, slow APIs, failed calls |
| Monitoring | Alerts | Alert rules and an email group | `ag-sn-prod` | Production only | Emails when the system is down, errors rise, pages are slow or the database fills up |
| Monitoring | Cost limit | Budget | `budget-sn` | One, shared | Emails when the monthly spend passes a set amount |
| Outside Azure | Web address records | DNS records at the current domain provider | app, api, uat-app, uat-api | Both | Point the addresses at Azure. HTTPS certificates are issued and renewed by Azure |

### How a change reaches production _(GitHub Actions)_

- **1Pull request**: developer opens it against the integration branch
- **2Automatic checks**: build, tests, database scripts, secret scan
- **3A person merges**: only when the checks pass
- **4UAT updated**: automatic, about 10 minutes
- **5Staff test in UAT**: as today
- **6Approval**: a named person approves the release
- **7New container starts**: backup first, then the tested image starts beside the live one
- **8Goes live**: traffic moves when the health check passes; no downtime

| When | What runs | Result | Approval |
| --- | --- | --- | --- |
| Pull request, backend | Compile, unit tests, start against an empty MySQL so every Flyway script runs, scan for secrets | Pass or fail shown on the pull request | None. Must pass before a person merges |
| Pull request, frontend | Install, lint, build | Pass or fail shown on the pull request | None. Must pass before a person merges |
| Merge to the integration branch | Build the Docker image once, label it with the commit and push it to the registry; deploy to UAT; Flyway runs at start; test that health check and login work | UAT updated in about 10 minutes | None |
| Release to production | Take the image already tested in UAT; back up the database; start it in production (Flyway runs here); traffic moves to it when the health check passes | Production updated with no downtime | A named person, before anything touches production |
| Roll back | Start the previous image again from the registry | Previous version live in minutes | The same approver. Database changes are not undone |
| Change to the Azure set-up | Show what would change; apply after approval | Servers match the templates | A named person |
| Android release | Build the signed app when a version is tagged | App file ready | A person uploads it to the Play Store |

### Environments and branches _(web addresses are proposals)_

| Environment | Branch | Database | Web addresses | Who deploys |
| --- | --- | --- | --- | --- |
| Local development | Feature branches | MySQL on the developer PC | localhost | Developer |
| UAT | Integration branches (`fund-enhanchement` backend, `fund-enhancement` frontend) | Azure UAT server | uat-app and uat-api under shreenidhifinance.com | Pipeline, automatically after a merge |
| Production | `main`, merged by a person only | Azure production server | app and api under shreenidhifinance.com | Pipeline, after approval |

### Before Needed before the move
The move cannot start without these

| Item | Detail | Ticket |
|---|---|---|
| Decide to move, and who owns the Azure account | Owner, payment, named admins with two-step login | Decision 7 |
| Take passwords and keys out of the code | The app must read them from settings; all are changed on move day | T-00 |
| Add a health check | Azure and the pipeline use it to know the app is up | T-00 |
| A lock on scheduled jobs | In each release the old and new containers run together for about a minute; without a lock the 5 jobs can run twice | T-00 |
| A Docker file for the backend | The recipe that turns the jar into a container image; none exists today | T-28 |
| Compare database settings with today's server | Version, letter case of table names, collation, time zone. Letter case cannot be changed after the server is created | T-28 |
| Frontend build must fail without an API address | Otherwise a wrong build points at a test address | T-00 |

### During Risks to handle in the move
Each one has a simple answer

| Item | Detail | Ticket |
|---|---|---|
| Database scripts run before the swap | Flyway runs when the new container starts. So approval comes first, and each script must also work with the old version | T-30 |
| Clock change | Azure runs on UTC. Set India time on the app and database, then check job times and "today" on reports in UAT | T-28 |
| Detailed logging is switched on | The main settings file logs every web request and email in detail. Lower it, or customer data lands in the log store | T-28 |
| Read-only database checks need a new route | The database is no longer open to the internet; staff reach it through a VPN or a jump box | T-28 |
| Go-live needs a planned stop | One evening: final copy, checks, switch addresses. The old server stays untouched for 2 weeks as a fallback | T-28 |
| Rolling back does not undo database changes | A backup is taken before every production release | T-30 |

### After Can follow after go-live
Not needed on day one

| Item | Detail | Ticket |
|---|---|---|
| Move customer documents to Blob Storage | Code change plus copying the old files; Cloudinary stays until then | T-29 |
| Second copy of the backend | A second container for busy hours, or to take over if one fails | T-28 |
| Standby database in a second zone | Takes over by itself if the main one fails; about doubles the database cost | Decision |
| Turn off plain HTTP in the Android app | Its config still allows unencrypted traffic | T-30 |
| Remove the HTTP and localhost origins | Only the new HTTPS addresses stay allowed | T-30 |

### Order of the move _(about 17 days for T-28 and 9 for T-30, one developer)_

| Step | Work | Who | Ticket | Days |
| --- | --- | --- | --- | --- |
| 1 | Decide; open the Azure account; named admins; monthly budget alert | Company | Decision 7 | — |
| 2 | Code changes: secrets from settings, health check, job lock, Docker file, India time, lower logging, frontend routing file | Developer | T-00, T-28 | 2 for T-28 |
| 3 | Automatic checks on every pull request, both repositories | Developer | T-30 | 2 |
| 4 | Write the templates and build UAT on Azure | Developer and Azure admin | T-28 | 5 |
| 5 | Automatic deploy to UAT with a quick test | Developer | T-30 | 2 |
| 6 | Practice the database move into UAT: copy, compare settings, compare row counts, time it | Developer prepares; a person with database access runs it | T-28 | 3 |
| 7 | Staff use UAT on Azure for 1 to 2 weeks | Staff | — | — |
| 8 | Build production: monitoring, alerts, firewall | Developer and Azure admin | T-28 | 4 |
| 9 | Production release with approval; practise a roll back and a database restore | Developer and approver | T-30 | 3 |
| 10 | Go-live on a planned evening: stop the old system, final copy, checks, switch addresses, watch for a week | Developer and Azure admin | T-28 | 3 |
| 11 | Android app built by the pipeline and released with the new address | Developer | T-30 | 2 |
| 12 | After go-live: documents to Blob Storage, second backend container, standby database | Developer | T-29 | separate |

### Decisions needed for Azure _(these expand decision 7 on the Review tab)_

1.  Move or stay, and who owns and pays for the Azure account.
2.  Who approves production releases. Suggested: two named people, either one can approve.
3.  UAT data: made-up data, or a copy of real data with names and numbers masked. A copy of real customer data needs the same protection as production.
4.  How long the system may be down, and how much data may be lost, if Azure has a failure. This decides whether to pay for the standby database.
5.  Firewall (Front Door) from day one, as recommended, or added later.
6.  The web addresses for production and UAT.
7.  How staff reach the production database for read-only checks: VPN or jump box.
8.  MySQL version: the same as today's server, or the newer long-term version after a test in UAT.

Checked in the code on 1 Dec 2026: backend is one Spring Boot jar on Java 17 with Flyway switched on at start-up; frontend is a Vite build that takes the API address at build time; the Android app is a Capacitor project that allows plain HTTP; uploads go through the Cloudinary library; neither repository has a pipeline, Docker file or deploy script. Not checked: how today's server is set up (version, time zone, database size, number of users); these come from whoever runs it. Only the backend runs as a container; the web screens are plain files and need none. Service sizes are starting points to adjust after a month of real use. Monthly cost is not estimated here; the sizes in the table go into the Azure pricing calculator. The production and non-prod property files were not opened.
