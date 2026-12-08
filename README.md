# BarLog: Calisthenics Workout Logging and Form Analysis System

IT342 Project — User Accounts and Authentication (Increments 1 & 2) and Workout Logging, History and Progress Analytics (Increment 3).

## Tech Stack
- **Frontend:** React (Vite), React Router, `@react-oauth/google`, Recharts, Lucide React
- **Backend:** Spring Boot 3.3, Spring Security, Spring Data JPA, Java 17+
- **Database:** PostgreSQL (hosted on Supabase; H2 in-memory for `test` profile)
- **Video storage:** AWS S3, private bucket, presigned upload/playback URLs (AWS SDK for Java v2)
- **Pose analysis:** Python, FastAPI, pretrained Ultralytics YOLO pose model (`barlog-analysis`)
- **Auth:** Google OAuth 2.0 (ID token), Email + Password (BCrypt), and JWT (HS256, 24h)

## Authentication & Account Features
- **Google OAuth 2.0:** First Google sign-in creates a user record (`google_id`, `email`, `display_name`, `avatar_url`) with role `PRACTITIONER` and verifies the Google ID token on the backend before issuing a signed JWT.
- **Email & Password Login:** Users can sign in with email and password (`POST /api/auth/login`). Google-authenticated users can set a password from their Profile page to enable email/password login.
- **Profile & Password Management:** Authenticated users can update their display name (`PATCH /api/auth/me`), set or change their password (`PATCH /api/auth/me/password`), and toggle preferred weight units (`KG` / `LB` via `PATCH /api/auth/me/preferences`).
- **Password Reset:** Supports requesting and applying reset tokens (`POST /api/auth/forgot-password`, `POST /api/auth/reset-password`).
- **Server-Side Logout:** Revokes the active JWT in `revoked_tokens`, so reusing a logged-out token returns `401`.
- **Role-Based Access:** `/api/dashboard/practitioner` requires `ROLE_PRACTITIONER`; all `/api/**` routes (except auth login/reset endpoints and `/error`) require authentication.

## Prerequisites
- JDK 17 or newer (note: if running tests with Mockito on Java 25+, pass `-DargLine="-Dnet.bytebuddy.experimental=true"`)
- Node.js 18 or newer
- A PostgreSQL database (Supabase Session Pooler or local PostgreSQL)
- A Google OAuth 2.0 Web Client ID

## Setup & Launch

### 1. Google OAuth
In Google Cloud Console, create an OAuth 2.0 Client ID (**Web application**) with authorized JavaScript origin `http://localhost:5173`. Add your Google account as a test user on the consent screen.

### 2. Backend (`barlog-back`)
Configure your database, Google Client ID, and JWT secret either via environment variables (`SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`, `GOOGLE_CLIENT_ID`, `JWT_SECRET`) or directly in `barlog-back/src/main/resources/application.properties` (do not commit real secrets):

```bash
export SPRING_DATASOURCE_URL="jdbc:postgresql://<host>:5432/postgres?sslmode=require"
export SPRING_DATASOURCE_USERNAME="postgres.<project-ref>"
export SPRING_DATASOURCE_PASSWORD="<db-password>"
export GOOGLE_CLIENT_ID="<your-client-id>.apps.googleusercontent.com"
export JWT_SECRET="$(openssl rand -base64 32)"
```

Run the backend (tables are created/updated automatically via Hibernate `ddl-auto=update`):

```bash
cd barlog-back
./mvnw spring-boot:run
```

*(On Windows PowerShell, use `.\mvnw.cmd spring-boot:run`.)*

To run the backend test suite (uses H2 in-memory `test` profile):

```bash
cd barlog-back
./mvnw clean test
```

The API runs at `http://localhost:8080`.

### 3. Frontend (`barlog-web`)
Create `barlog-web/.env` (see `barlog-web/.env.example`):

```env
VITE_API_URL=http://localhost:8080/api
VITE_USE_MOCK=false
VITE_GOOGLE_CLIENT_ID=<your-client-id>.apps.googleusercontent.com
```

Run the dev server:

```bash
cd barlog-web
npm install
npm run dev
```

Open `http://localhost:5173`.

### 4. Pose-analysis service (`barlog-analysis`, optional)
Needed only for rep counting and form feedback on uploaded videos. Uses a **pretrained** Ultralytics YOLO pose model
(no training). See [barlog-analysis/README.md](barlog-analysis/README.md) for credits and details.

```powershell
cd barlog-analysis
python -m venv .venv
.venv\Scripts\pip install --index-url https://download.pytorch.org/whl/cpu torch==2.15.0 torchvision==0.29.2
.venv\Scripts\pip install -r requirements-dev.txt
.venv\Scripts\uvicorn barlog_analysis.app:app --port 8001
```
The backend calls it at `ANALYSIS_URL` (default `http://localhost:8001`) and passes a short-lived presigned URL to the
clip, so the service can run on a different machine than the API. If the service is down, uploads still succeed and the
video is marked `SERVICE_UNAVAILABLE` until you click "Analyze again".

### 5. Video storage (AWS S3)
Videos never pass through the API. The browser asks the API for a **presigned PUT URL** (bound to the file's type and
size, valid 15 minutes), uploads straight to S3, then confirms; the API checks the object exists before linking it to
the set. Playback and the analysis service use **presigned GET URLs** (playback URLs expire after 15 minutes).

- **Local development** needs nothing: `VIDEO_STORAGE=local` (the default) keeps files under `barlog-back/uploads/`
  and issues the same kind of signed URLs from the API itself.
- **S3** (deployment): set these in `barlog-back/.env` or the host's environment:

```env
VIDEO_STORAGE=s3
S3_BUCKET=<your-bucket>
AWS_REGION=<bucket-region, e.g. ap-southeast-1>
AWS_ACCESS_KEY_ID=<access key of the IAM user below>
AWS_SECRET_ACCESS_KEY=<secret key>
```

1. Create the bucket with **Block all public access** left on. Nothing in it is ever public.
2. Bucket → Permissions → **CORS**, so the browser can PUT to it (add your deployed web origin):

```json
[
  {
    "AllowedOrigins": ["http://localhost:5173", "https://<your-web-app-domain>"],
    "AllowedMethods": ["PUT", "GET", "HEAD"],
    "AllowedHeaders": ["content-type"],
    "ExposeHeaders": ["ETag"],
    "MaxAgeSeconds": 3000
  }
]
```

3. Create an IAM user for the API with only this policy, then create an access key for it:

```json
{
  "Version": "2012-10-17",
  "Statement": [
    { "Effect": "Allow", "Action": ["s3:PutObject", "s3:GetObject", "s3:DeleteObject"],
      "Resource": "arn:aws:s3:::<your-bucket>/videos/*" },
    { "Effect": "Allow", "Action": "s3:ListBucket", "Resource": "arn:aws:s3:::<your-bucket>" }
  ]
}
```
`s3:ListBucket` lets S3 answer "not found" (instead of "access denied") when a video is confirmed before it finished
uploading.

## Running the Backend Tests
The backend tests are JUnit 5 + Spring Boot Test (MockMvc) and run against an **in-memory H2 database** with the `test` profile. They need no `.env`, no Supabase, no AWS account and no running pose service: S3 presigning runs offline with fake credentials, and the pose service is mocked.

**Requirements:** JDK 17 or newer (tested on 17, 21 and 27). Maven is not needed; the wrapper downloads it.

```bash
cd barlog-back
./mvnw test                 # Linux / macOS
mvnw.cmd test               # Windows
```

Expected result: `Tests run: 53, Failures: 0, Errors: 0, Skipped: 0` and `BUILD SUCCESS`.

Run one class or one test:
```bash
./mvnw test -Dtest=CoreFeatureTest
./mvnw test -Dtest=CoreFeatureTest#getSessions_noToken_returns401
```

| Test class (`barlog-back/src/test/java/com/barlog/barlog_back/`) | Covers |
|---|---|
| `workout/CoreFeatureTest` | Core feature rules, one per test: valid requests (201), validation (400), no or tampered token (401), another user's records (404), business rules (409) |
| `workout/WorkoutControllerIntegrationTest` | Full workout flow, per-set reps and holds, progress filters, pagination, ownership |
| `video/VideoControllerIntegrationTest` | Presigned upload → confirm → analysis → playback → delete; pose service down, waking up or rejecting the request |
| `video/StorageFailureIntegrationTest` | Video storage (S3) unavailable returns a 503 JSON message and leaves the set untouched |
| `video/S3VideoStorageTest` | Presigned URLs are private, short-lived and bound to type and size; slow or unreachable S3 times out with a 503 |
| `shared/ErrorResponseIntegrationTest` | Unknown endpoint 404, wrong method 405, malformed JSON 400, no internals in error bodies |
| `auth/AuthServiceTest`, `security/JwtTokenProviderTest` | Password login, BCrypt, JWT signing, expiry and revocation |
| `journal/JournalControllerIntegrationTest` | Post-session journal CRUD and ownership |
| `shared/ProductionConfigCheckTest`, `shared/HealthControllerIntegrationTest` | Production refuses unsafe config; public health check |

Reports are written to `barlog-back/target/surefire-reports/`. `python scripts/run_tests.py` runs these together with the pose-service tests and the web build.

## Scripts
Python 3.10+, standard library only (Linux, macOS, Windows). Run them from the repo root.

| Command | What it does |
|---|---|
| `python scripts/run_local.py` | Starts the pose service (:8001), API (:8080) and web app (:5173) with prefixed output, waits until each is healthy, then prints the URL. Ctrl+C stops all of them; if one crashes, the others are stopped too. Loads the repo-root `.env` for the API. `--no-analysis`, `--no-api`, `--no-web` skip a part |
| `python scripts/api_smoke_test.py --token <JWT>` | End-to-end checks against a running API: health, JWT required, login, catalogue, session rules, set validation, ownership (404), progress, and with `--video clip.mp4` the presigned upload, pose analysis and playback. Cleans up after itself unless `--keep`. Use `--email/--password` for a password account, or get a JWT from the browser console with `localStorage.getItem('barlog.token')`. `--api` targets a deployed API |
| `python scripts/analyze_videos.py ~/Videos/clips` | Sends every clip in a folder straight to the local pose service and prints the detected exercise, reps or hold time, and feedback per clip (`--exercise`, `--json results.json`) |
| `python scripts/run_tests.py` | Runs the backend tests, the pose-service tests and the web build, then prints a summary (`api`, `pose`, `web` to pick) |

## Deployment
BarLog runs on free tiers: Vercel (web), Render (API, Docker), Hugging Face Spaces (pose service, Docker),
Supabase (database) and AWS S3 (videos), with UptimeRobot keeping everything awake. Step-by-step guide:
[docs/DEPLOYMENT.md](docs/DEPLOYMENT.md). `GET /api/health` is public for the uptime pinger, and with
`BARLOG_PRODUCTION=true` the API refuses to start on unsafe development defaults.

## API Endpoints
| Method | Path | Auth | Description |
|---|---|---|---|
| `POST` | `/api/auth/google` | Public | Verify Google ID token, create or find user, return JWT and user |
| `POST` | `/api/auth/login` | Public | Authenticate with email and password, return JWT and user |
| `POST` | `/api/auth/forgot-password` | Public | Generate a password reset token |
| `POST` | `/api/auth/reset-password` | Public | Reset password using a valid reset token |
| `GET` | `/api/auth/me` | Bearer JWT | Get current user profile |
| `PATCH` | `/api/auth/me` | Bearer JWT | Update display name / avatar URL |
| `PATCH` | `/api/auth/me/password` | Bearer JWT | Set a new password or change existing password |
| `PATCH` | `/api/auth/me/preferences` | Bearer JWT | Update preferred weight unit (`KG` / `LB`) |
| `POST` | `/api/auth/logout` | Bearer JWT | Revoke the current JWT |
| `GET` | `/api/dashboard/practitioner` | `ROLE_PRACTITIONER` | Practitioner dashboard |
| `GET` | `/api/health` | Public | Health check (also queries the database); used by the uptime pinger |
| `GET` | `/api/exercises` | `ROLE_PRACTITIONER` | Predefined exercise catalogue with progression stages (FR-006) |
| `GET` | `/api/sessions?page=0&size=20` | `ROLE_PRACTITIONER` | Own workout sessions with sets, newest first, paginated (`size` 1–100; returns `items`, `page`, `size`, `totalItems`, `totalPages`, `hasNext`) (FR-025) |
| `GET` | `/api/sessions/active` | `ROLE_PRACTITIONER` | The unfinished session, or `204` if none |
| `POST` | `/api/sessions` | `ROLE_PRACTITIONER` | Start a workout session (FR-005) |
| `GET` | `/api/sessions/{id}` | `ROLE_PRACTITIONER` | Get one session with its sets |
| `PATCH` | `/api/sessions/{id}` | `ROLE_PRACTITIONER` | Edit session notes |
| `PATCH` | `/api/sessions/{id}/finish` | `ROLE_PRACTITIONER` | Conclude a session (needs at least one set) |
| `DELETE` | `/api/sessions/{id}` | `ROLE_PRACTITIONER` | Delete a session and its sets |
| `POST` | `/api/sessions/{id}/sets` | `ROLE_PRACTITIONER` | Log a set: exercise, progression, reps, added kg, RPE, notes (FR-007..009) |
| `GET` | `/api/sets/{id}` | `ROLE_PRACTITIONER` | Get one set |
| `PATCH` | `/api/sets/{id}` | `ROLE_PRACTITIONER` | Edit a set |
| `DELETE` | `/api/sets/{id}` | `ROLE_PRACTITIONER` | Delete a set (remaining sets are renumbered) |
| `GET` | `/api/sets?hasVideo=true` | `ROLE_PRACTITIONER` | Own sets that have an analyzed video, for Compare (FR-027) |
| `GET` | `/api/progress?range=7\|30\|90\|all&exerciseId=` | `ROLE_PRACTITIONER` | Volume, max reps and session count per day (FR-021..023) |
| `GET` | `/api/journal` | `ROLE_PRACTITIONER` | All post-session journal entries, newest first |
| `GET` | `/api/sessions/{id}/journal` | `ROLE_PRACTITIONER` | The journal entry for a session, or `204` if none |
| `PUT` | `/api/sessions/{id}/journal` | `ROLE_PRACTITIONER` | Write or update "How do you feel after this session?" (mood, energy, tags, text); session must be finished |
| `DELETE` | `/api/sessions/{id}/journal` | `ROLE_PRACTITIONER` | Delete the journal entry |
| `POST` | `/api/sets/{id}/video/upload-url` | `ROLE_PRACTITIONER` | Validate type (MP4/MOV/WebM) and size (max 100 MB), return a presigned PUT URL valid 15 minutes (FR-012, FR-013) |
| `POST` | `/api/sets/{id}/video/confirm` | `ROLE_PRACTITIONER` | After the PUT: check the object exists, link it to the set (replacing any previous video) and start pose analysis; `202` (FR-014, FR-015) |
| `POST` | `/api/videos/{id}/reanalyze` | `ROLE_PRACTITIONER` | Run the analysis again (e.g. after the analysis service was offline) |
| `PUT`/`GET` | `/api/storage/object?key=&exp=&sig=` | Signed URL | Local storage only: the presigned upload/playback URLs when `VIDEO_STORAGE=local` |

All workout and journal endpoints are scoped to the signed-in user; another user's session or set id returns `404`.

## Security Notes
- `.env` files, `barlog-back/.m2/`, and `node_modules/` are gitignored. Never commit database passwords, JWT secrets, or real `application.properties` credentials.
