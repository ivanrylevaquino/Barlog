# Deploying BarLog (free tiers)

Every part runs on a free plan with no time limit. No credit card is needed, except for AWS if you store videos on
S3 (option 2A); Supabase Storage (option 2B) needs none.

```mermaid
flowchart LR
    B[Browser] -->|React app| V[Vercel]
    B -->|REST + JWT| R[Render: Spring Boot API]
    B -->|presigned PUT / GET| S[(S3 storage: videos)]
    R -->|JDBC| D[(Supabase: PostgreSQL)]
    R -->|presign, check upload| S
    R -->|POST /analyze + X-Api-Key| H[Hugging Face Space: pose service]
    H -->|presigned GET| S
    U[UptimeRobot] -.->|every 5 min| R
    U -.->|every 5 min| H
```

| Part | Host | Free tier notes |
|---|---|---|
| Web app (`barlog-web`) | Vercel (Hobby) | Static files, never sleeps |
| API (`barlog-back`) | Render (Free web service, Docker) | 512 MB RAM, 750 hours/month (enough for one service all month), **sleeps after 15 min without traffic** |
| Pose service (`barlog-analysis`) | Hugging Face Spaces (Docker, CPU basic) | 2 vCPU, 16 GB RAM, **sleeps after 48 h without traffic** |
| Database | Supabase (Free) | **Pauses after 7 days without activity** |
| Videos | AWS S3, or Supabase Storage through its S3 API | Private bucket. S3: a demo's worth of clips costs cents at most. Supabase: 1 GB free |
| Keep-awake | UptimeRobot (Free) | Pings every 5 minutes, which stops all three of the above from sleeping |

The API also retries the pose service for about a minute if it is waking up, and only then marks a video
"analysis offline" with an **Analyze again** button.

## 0. Before you start
Merge the branches into `main` (Render deploys `main`). Generate one random key for the API ↔ pose-service link and
keep it somewhere safe; you paste it into both Render and Hugging Face:

```bash
python -c "import secrets; print(secrets.token_hex(24))"
```

## 1. Supabase (database)
1. If the database password was ever committed, reset it: **Project Settings → Database → Reset database password**.
2. **Connect** (top bar) → **Session pooler**. Note the host, port `5432`, user `postgres.<project-ref>` and password.
   Use the pooler, not the direct connection: the direct host is IPv6-only and Render cannot reach it.
3. The JDBC URL for Render is:
   `jdbc:postgresql://aws-0-<region>.pooler.supabase.com:5432/postgres?sslmode=require`

Tables are created automatically on the API's first start (`ddl-auto=update`).

## 2. Video storage
The API talks the S3 protocol, so any S3-compatible store works. Pick one; switching later only means changing the
Render variables in step 5 (videos already uploaded stay in the old store).

### 2A. AWS S3
Follow **README → 5. Video storage (AWS S3)**: private bucket, CORS rule, an IAM user limited to the bucket, and an
access key. Leave the CORS `AllowedOrigins` with `http://localhost:5173` for now; you add the Vercel URL in step 6.
Leave `S3_ENDPOINT` empty on Render.

### 2B. Supabase Storage (S3-compatible, same project as the database)
1. **Storage → New bucket**: name `barlog-videos`, **Public bucket off** (videos are only reached through presigned
   URLs).
2. **Storage → Settings → S3 Connection**: turn on the S3 protocol if it is off. Note the **Endpoint**
   (`https://<project-ref>.supabase.co/storage/v1/s3`) and **Region**.
3. Same page → **S3 Access Keys → New access key**. Copy the access key ID and secret now; the secret is shown once.
   These keys bypass row-level security, so keep them on the server (Render) only.
4. In step 5 set `S3_BUCKET=barlog-videos`, `AWS_REGION` = the region from step 2, `AWS_ACCESS_KEY_ID` /
   `AWS_SECRET_ACCESS_KEY` = the Supabase keys, and `S3_ENDPOINT` = the endpoint. There is no bucket CORS to set.

## 3. Hugging Face Space (pose service)
1. huggingface.co → **New Space**: name `barlog-analysis`, SDK **Docker** (Blank), hardware **CPU basic (free)**.
2. Put the contents of the `barlog-analysis` folder at the root of the Space: `README.md` (its header configures the
   Space), `Dockerfile`, `.dockerignore`, `requirements.txt` and the `barlog_analysis/` folder. Either drag them into
   **Files → Add file → Upload files**, or with git (use a Hugging Face *write* access token as the password):
   ```bash
   git clone https://huggingface.co/spaces/<hf-user>/barlog-analysis hf-space
   cp -r barlog-analysis/{README.md,Dockerfile,.dockerignore,requirements.txt,barlog_analysis} hf-space/
   cd hf-space && git add -A && git commit -m "Deploy pose service" && git push
   ```
3. **Settings → Variables and secrets → New secret**: `ANALYSIS_API_KEY` = the key from step 0.
4. The first build takes several minutes (it installs PyTorch and bakes in the model weights). When it shows
   **Running**, open `https://<hf-user>-barlog-analysis.hf.space/health`; it should return `{"status":"ok",...}`.

## 4. Vercel (web app)
1. vercel.com → **Add New → Project** → import the GitHub repo. **Root Directory:** `barlog-web` (Vite is detected).
2. Environment variables:

   | Name | Value |
   |---|---|
   | `VITE_API_URL` | `https://barlog-api.onrender.com/api` (the Render URL from step 5; fix it afterwards if Render picks another name) |
   | `VITE_GOOGLE_CLIENT_ID` | your Google OAuth Web Client ID |

3. Deploy and note the URL, e.g. `https://barlog.vercel.app`.

## 5. Render (API)
1. render.com → **New → Blueprint** → pick the repo. It reads `render.yaml` and creates `barlog-api` (free, Singapore).
   `JWT_SECRET` is generated for you; `BARLOG_PRODUCTION=true` and `VIDEO_STORAGE=s3` are preset.
2. Fill in the values it asks for:

   | Name | Value |
   |---|---|
   | `DB_URL` | JDBC URL from step 1 |
   | `DB_USERNAME` | `postgres.<project-ref>` |
   | `DB_PASSWORD` | Supabase database password |
   | `GOOGLE_CLIENT_ID` | same Client ID as on Vercel |
   | `CORS_ALLOWED_ORIGIN` | the Vercel URL from step 4 (comma-separate several, e.g. add `http://localhost:5173`) |
   | `S3_BUCKET`, `AWS_REGION` | your bucket and its region |
   | `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY` | the IAM user's access key (2A) or the Supabase S3 access key (2B) |
   | `S3_ENDPOINT` | empty for AWS S3 (2A); the Supabase S3 endpoint for 2B |
   | `ANALYSIS_URL` | `https://<hf-user>-barlog-analysis.hf.space` |
   | `ANALYSIS_API_KEY` | the key from step 0 (same as on Hugging Face) |

3. If anything unsafe is missing (development JWT secret, local video storage, no analysis key, localhost database or
   CORS), the deploy **fails on purpose** and the log lists exactly what to fix.
4. When it is live, `https://barlog-api.onrender.com/api/health` returns `{"status":"ok","database":"up",...}`.
   If Render gave the service a different URL, update `VITE_API_URL` on Vercel and redeploy there.

## 6. Connect the last pieces
- **Google Cloud Console → APIs & Services → Credentials →** your OAuth Web client → **Authorized JavaScript
  origins:** add the Vercel URL. While the consent screen is in *Testing*, only listed test users can sign in, so add
  every account you will demo with.
- **AWS S3 only (2A) → bucket → Permissions → CORS:** add the Vercel URL to `AllowedOrigins`.
- **UptimeRobot → Add monitor** (HTTP(s), every 5 minutes), one for each:
  `https://barlog-api.onrender.com/api/health` and `https://<hf-user>-barlog-analysis.hf.space/health`.

## 7. Check it end to end
1. Open the Vercel URL, sign in with Google.
2. Start a workout, drop in a short side-view clip (whole body in frame, good light).
3. The set shows **Analyzing…**, then reps and form feedback; the video plays with the skeleton, and the
   **Hide skeleton** button turns it off.
4. Log a second clip of the same exercise and open **Compare**: both play with skeletons; **Play both** syncs them.
5. **Progress** and **History** show the sessions.

If an upload fails right away, check the API log for `S3 request ... failed`, then the bucket CORS origins (2A) or
the `S3_ENDPOINT`, region and keys (2B). If analysis says it is offline, open the Space's
`/health` (it may be waking up or still building) and press **Analyze again**.

## On presentation day
- Open the site and both `/health` URLs 10 minutes before, so nothing is waking up while you present.
- Have one or two short clips ready on the laptop.
- Make sure the account you demo with is a test user on the Google consent screen.
