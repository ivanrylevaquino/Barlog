# BarLog Web (React + Vite)

Web client for BarLog: workout logging, set videos with the pose skeleton overlay, history, progress charts,
side-by-side comparison and the post-session journal. It talks to the Spring Boot API in `barlog-back`.

## Run
```bash
npm install
cp .env.example .env   # set VITE_API_URL and VITE_GOOGLE_CLIENT_ID
npm run dev            # http://localhost:5173
```

| Variable | Meaning |
|---|---|
| `VITE_API_URL` | API base URL including `/api`, e.g. `http://localhost:8080/api` |
| `VITE_GOOGLE_CLIENT_ID` | Google OAuth 2.0 Web Client ID |
| `VITE_USE_MOCK` | `true` = in-memory fake data for UI work only. Leave unset or `false` everywhere else |

All backend calls live in `src/api/index.js`. Videos are uploaded straight to S3 with a presigned URL from the API.

## Deploy
Vercel, with this folder as the project root; `vercel.json` sends every route to `index.html` so React Router
handles deep links. Steps in [docs/DEPLOYMENT.md](../docs/DEPLOYMENT.md).

## Expected data shapes
| Call | Returns |
|---|---|
| `POST /auth/google` | `{ token, user: { id, displayName, email, avatarUrl } }` |
| `GET /exercises` | `[{ id, name, type: PUSH_UP/PULL_UP/SQUAT/DIP, category, analysisSupported }]` |
| `GET /sessions` | `[{ id, date, endedAt, notes, sets: [Set] }]` newest first |
| `Set` | `{ id, sessionId, sessionDate, exerciseId, exerciseName, setNumber, reps, progression, weightKg, rpe, notes, createdAt, video }` |
| `video` | `null` or `{ id, url (presigned GET, 15 min), status: UPLOADED/PROCESSING/COMPLETED/FAILED, analysis, durationSeconds }` |
| `analysis` | `{ overall: GOOD/NEEDS_IMPROVEMENT/FAILED, repsDetected, summary, failureReason, items: [{ type: POSITIVE/WARNING/ERROR, t, text }] }` |
| `GET /progress?range=30&exerciseId=1` | `{ totals: { volume, maxReps, sessions }, points: [{ date, volume, maxReps, sessions }] }` |

The set detail page polls `GET /sets/:id` every 3 s while `video.status` is `UPLOADED` or `PROCESSING`.

## Pages
`/login` · `/` home · `/workout` · `/history` · `/sets/:id` · `/journal` · `/journal/:sessionId` · `/progress` · `/compare` · `/profile`
