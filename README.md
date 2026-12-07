# FounderReach

FounderReach helps founders discover relevant startup contacts, organize saved companies, prepare personalized email drafts, and track outreach.

**GitHub repository:** [kuldeepbana200/Founder_reach](https://github.com/kuldeepbana200/Founder_reach)

## Features

- Create an account and maintain a founder profile.
- Upload a resume, review extracted information, and choose what to add to your profile.
- Discover and save founder/company records with their source information.
- Generate and edit email drafts for saved companies.
- Track outreach and review email-send history.
- Send individual or bulk test emails only to a configured test inbox.

## Tech stack

- Frontend: React, TypeScript, Vite, Tailwind CSS
- Backend: Java 21, Spring Boot, Maven
- Database: PostgreSQL with Flyway migrations

## Prerequisites

Install:

- Java Development Kit (JDK) 21
- Maven 3.9 or later
- Node.js 20.19+ or 22.12+
- Docker Desktop (recommended for local PostgreSQL), or a local PostgreSQL server

## Run locally (Windows PowerShell)

### 1. Get the project

```powershell
git clone https://github.com/kuldeepbana200/Founder_reach.git
Set-Location Founder_reach
```

### 2. Start PostgreSQL

From the project root:

```powershell
docker compose up -d db
```

The development database is available at `localhost:5432` with database `founderreach`, username `founderreach`, and password `dev-only-founderreach`. These credentials are for local development only.

### 3. Configure and start the backend

Create a local backend environment file from the example:

```powershell
Copy-Item .env.example backend\.env
notepad backend\.env
```

In `backend\.env`, set `DB_PASSWORD` to `dev-only-founderreach` when using the included Docker Compose database. The example already has the matching database URL and username.

To enable test email sending, set `OUTREACH_TEST_RECIPIENT` to an inbox you control. Sending also requires valid SMTP settings (`MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, and `MAIL_PASSWORD`). Leave the test recipient unset to keep sending disabled. The application does not send email to founder addresses; individual and bulk sends are routed to the configured test inbox.

Start the backend:

```powershell
Set-Location backend
mvn spring-boot:run
```

The backend runs at `http://localhost:8080`. Flyway applies the database migrations at startup.
The curated founder master seed is packaged with the backend and imported by its forward-only Flyway migration. Imported public contacts remain unverified and are not authorized for real outreach.

### 4. Install and start the frontend

Open a second terminal at the project root:

```powershell
Set-Location frontend
npm ci
npm run dev
```

Open the local URL printed by Vite (normally `http://localhost:5173`). The frontend proxies `/api` requests to the backend on port `8080`.

### Stop local services

Stop the frontend and backend with `Ctrl+C` in their terminals. Stop PostgreSQL with this command from the project root:

```powershell
docker compose down
```

The named PostgreSQL data volume is preserved, so your local data remains for the next run.

## First use

1. Create an account or log in.
2. Complete your founder profile; upload and review a resume if desired.
3. Discover founder/company records and save the ones you want to follow up with.
4. Open **Email Drafts** to generate a draft for a saved company, review it, and save any edits.
5. Add the founder to the Outreach Tracker and record follow-up activity as needed.
6. Configure the test inbox and SMTP settings before attempting individual or bulk test sends.

## Useful commands

Run these from their respective directories:

```powershell
# frontend/
npm run build

# backend/
mvn test
```

## Local configuration and security

- `backend\.env` is local configuration and must not be committed. Do not put credentials or personal inbox details in source files.
- The Compose database password is intended only for local development. Use managed secrets and HTTPS for any deployed environment.
- Email sending is disabled when `OUTREACH_TEST_RECIPIENT` is missing or invalid. Configure a test inbox you control; do not use a founder's address as the test recipient.
- Resume files are stored by the backend for the authenticated account. Avoid using sensitive documents in shared or public environments.

## Deploy to Railway

The root `Dockerfile` builds the React app and packages it into Spring Boot's static resources; Railway runs the resulting single application service alongside a separate managed PostgreSQL service. The service listens on Railway's injected `PORT`, serves both the app and `/api/**` on the same domain, and uses `/api/health` for its health check.

Create a PostgreSQL service, then configure the application service variables using Railway's private PostgreSQL references:

```text
DB_URL=jdbc:postgresql://${{Postgres.PGHOST}}:${{Postgres.PGPORT}}/${{Postgres.PGDATABASE}}
DB_USERNAME=${{Postgres.PGUSER}}
DB_PASSWORD=${{Postgres.PGPASSWORD}}
COOKIE_SECURE=true
FRONTEND_BASE_URL=https://<your-application-domain>
RESUME_STORAGE_DIR=/data/resumes
MAIL_HOST=<your-smtp-host>
MAIL_PORT=587
MAIL_USERNAME=<your-smtp-username>
MAIL_PASSWORD=<your-smtp-password>
OUTREACH_TEST_RECIPIENT=<an-inbox-you-control>
```

Replace `Postgres` with the actual Railway PostgreSQL service name. Attach a persistent volume to the application service at `/data`; the app creates `/data/resumes` on startup. Leave `OUTREACH_TEST_RECIPIENT` unset to keep email sending blocked. When set, delivery remains restricted to that test inbox, never founder addresses. Configure secrets in Railway, not in source files.
