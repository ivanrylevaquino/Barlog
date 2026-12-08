// ─────────────────────────────────────────────────────────────
// The ONE place the UI talks to a backend.
// Every page calls `api.something()`. The `real` object below talks to the Spring Boot API;
// set VITE_USE_MOCK=true only to work on the UI with in-memory fake data (never in a deployment).
// ─────────────────────────────────────────────────────────────
import * as mock from './mock';
import { videoDuration } from '../utils';

const USE_MOCK = import.meta.env.VITE_USE_MOCK === 'true';
const BASE = import.meta.env.VITE_API_URL || '/api/v1';

const TIMEOUT_MS = 30000;

async function http(path, { method = 'GET', body } = {}) {
  const token = localStorage.getItem('barlog.token');
  let res;
  try {
    res = await fetch(BASE + path, {
      method,
      headers: {
        ...(body ? { 'Content-Type': 'application/json' } : {}),
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
      },
      body: body ? JSON.stringify(body) : undefined,
      signal: AbortSignal.timeout(TIMEOUT_MS), // never leave a page spinning on a hung request
    });
  } catch (e) {
    const err = new Error(e?.name === 'TimeoutError'
      ? 'The server is taking too long to answer. Try again in a moment.'
      : 'Cannot reach the BarLog server. Check your connection and try again.');
    err.status = 0;
    throw err;
  }
  if (res.status === 401 && !['/auth/login', '/auth/google', '/auth/me/password'].some((p) => path.startsWith(p))) {
    localStorage.removeItem('barlog.token');
    window.location.href = '/login';
  }
  if (!res.ok) {
    const text = await res.text();
    let message = text;
    try { message = JSON.parse(text).message || text; } catch {
      // Not our JSON (e.g. a hosting proxy's HTML error page): don't show raw markup to the user
      if (res.status >= 500 || text.trimStart().startsWith('<')) message = 'The server is unavailable right now. Try again in a moment.';
    }
    const err = new Error(message || `Request failed (${res.status})`);
    err.status = res.status;
    throw err;
  }
  // Some endpoints answer with an empty body (204 No Content, 202 Accepted): treat that as null.
  const text = await res.text();
  return text ? JSON.parse(text) : null;
}

const qs = (o) => {
  const p = new URLSearchParams(Object.entries(o).filter(([, v]) => v !== undefined && v !== null && v !== ''));
  return p.toString() ? `?${p}` : '';
};

const real = {
  // FR-001..003: send the Google ID token or email/password, get back { token, user }
  loginWithGoogle: (idToken) => http('/auth/google', { method: 'POST', body: { idToken } }),
  loginWithPassword: ({ email, password }) => http('/auth/login', { method: 'POST', body: { email, password } }),
  getMe: () => http('/auth/me'),
  updateProfile: (data) => http('/auth/me', { method: 'PATCH', body: data }),
  changePassword: ({ currentPassword, newPassword }) => http('/auth/me/password', { method: 'PATCH', body: { currentPassword, newPassword } }),
  forgotPassword: (email) => http('/auth/forgot-password', { method: 'POST', body: { email } }),
  resetPassword: ({ token, newPassword }) => http('/auth/reset-password', { method: 'POST', body: { token, newPassword } }),
  logout: () => http('/auth/logout', { method: 'POST' }),

  // FR-006: [{ id, name, type: 'PUSH_UP'|'PULL_UP'|'SQUAT'|'DIP', category, analysisSupported }]
  getExercises: () => http('/exercises'),

  // FR-005
  // Paginated, newest first -> { items, page, size, totalItems, totalPages, hasNext }
  listSessions: (page = 0, size = 20) => http(`/sessions?page=${page}&size=${size}`),
  getActiveSession: () => http('/sessions/active'), // null (204) when no workout is in progress
  getSession: (id) => http(`/sessions/${id}`),
  createSession: ({ notes }) => http('/sessions', { method: 'POST', body: { notes } }),
  updateSession: (id, { notes }) => http(`/sessions/${id}`, { method: 'PATCH', body: { notes } }),
  finishSession: (id) => http(`/sessions/${id}/finish`, { method: 'PATCH' }),
  deleteSession: (id) => http(`/sessions/${id}`, { method: 'DELETE' }),

  // FR-007..009: { exerciseId, progression, reps, weightKg, rpe, notes }
  addSet: (sessionId, set) => http(`/sessions/${sessionId}/sets`, { method: 'POST', body: set }),
  getSet: (setId) => http(`/sets/${setId}`),
  updateSet: (setId, set) => http(`/sets/${setId}`, { method: 'PATCH', body: set }),
  deleteSet: (setId) => http(`/sets/${setId}`, { method: 'DELETE' }),

  // Post-session journal: { mood, energy, tags, body }
  listJournal: () => http('/journal'),
  getJournal: (sessionId) => http(`/sessions/${sessionId}/journal`), // null (204) when not written yet
  saveJournal: (sessionId, entry) => http(`/sessions/${sessionId}/journal`, { method: 'PUT', body: entry }),
  deleteJournal: (sessionId) => http(`/sessions/${sessionId}/journal`, { method: 'DELETE' }),

  // Set to false to hide the video upload box on Set Detail.
  videoUploadEnabled: true,

  // FR-012..015: 1) the API validates the file and returns a presigned PUT,
  // 2) the browser uploads straight to S3 (video bytes never go through the API),
  // 3) confirm, so the API checks the object landed and starts pose analysis in the background.
  async uploadVideo(setId, file) {
    const ticket = await http(`/sets/${setId}/video/upload-url`, {
      method: 'POST',
      body: { fileName: file.name, contentType: file.type, sizeBytes: file.size },
    });
    const duration = videoDuration(file); // read while the upload runs
    let put;
    try {
      put = await fetch(ticket.uploadUrl, { method: 'PUT', headers: ticket.headers, body: file });
    } catch {
      throw new Error('Could not reach video storage. Check your connection and try again.');
    }
    if (!put.ok) throw new Error('Uploading the video failed. Try again.');
    return http(`/sets/${setId}/video/confirm`, {
      method: 'POST',
      body: { key: ticket.key, fileName: file.name, durationSeconds: await duration },
    });
  },
  reanalyzeVideo: (videoId) => http(`/videos/${videoId}/reanalyze`, { method: 'POST' }),

  // Sets that have analyzed videos, newest first. Used by Compare.
  listVideoSets: () => http('/sets?hasVideo=true'),

  // FR-021..023 (progression needs exerciseId) -> { totals: { volume, maxReps, sessions }, points: [{ date, volume, maxReps, sessions }] }
  getProgress: ({ range, exerciseId, progression }) => http(`/progress${qs({ range, exerciseId, progression })}`),
};

export const api = USE_MOCK ? mock : real;
