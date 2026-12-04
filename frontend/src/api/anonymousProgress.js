import { apiFetch } from './api.js';

const WON_FLAG_PREFIX = 'anonymousModeWon_';
const WIN_TIME_PREFIX = 'anonymousWinTime_';

export function anonymousWonFlagKey(mode) {
    return `${WON_FLAG_PREFIX}${mode}`;
}

/**
 * Reads the anonymous session and replaces the per-mode "won as anonymous" flags with its
 * completedModesToday, so flags left over from a previous day are dropped. Source of truth is
 * AnonymousSessionDto.completedModesToday — the only reliable signal, since
 * GuessAttempt.isCorrect() is not serialized.
 *
 * Side effect: hitting /api/players/anonymous/me also ensures the ANON_SESSION_ID cookie
 * exists, which the backend later needs to perform the merge.
 *
 * Returns the fetched AnonymousSessionDto (or null on failure) so callers can read
 * scoreTimestamps from the same request instead of issuing a second fetch.
 */
export async function syncAnonymousWonModes() {
    const res = await apiFetch('/api/players/anonymous/me');
    if (!res.ok || !res.data) return null;

    const completedModes = res.data.completedModesToday ?? [];
    removeKeysWithPrefixes([WON_FLAG_PREFIX]);
    completedModes.forEach((mode) => markAnonymousModeWon(mode));

    return res.data;
}

/** Persists the "won as anonymous" flag right after a live win, without waiting for the next sync. */
export function markAnonymousModeWon(mode) {
    localStorage.setItem(anonymousWonFlagKey(mode), '1');
}

/** Whether at least one "won as anonymous" flag is currently stored. */
export function hasAnyAnonymousWonFlag() {
    for (let i = 0; i < localStorage.length; i += 1) {
        if (localStorage.key(i)?.startsWith(WON_FLAG_PREFIX)) return true;
    }
    return false;
}

/**
 * Removes every trace of anonymous-session progress from localStorage: both the "won as
 * anonymous" flags (anonymousModeWon_*) and the cached win timestamps (anonymousWinTime_*).
 * Called once the player is authenticated — at that point all of this is meaningless and the
 * backend merge (if any) has already run.
 */
export function clearAnonymousProgress() {
    removeKeysWithPrefixes([WON_FLAG_PREFIX, WIN_TIME_PREFIX]);
}

function removeKeysWithPrefixes(prefixes) {
    const keysToRemove = [];
    for (let i = 0; i < localStorage.length; i += 1) {
        const key = localStorage.key(i);
        if (prefixes.some((prefix) => key?.startsWith(prefix))) {
            keysToRemove.push(key);
        }
    }
    keysToRemove.forEach((key) => localStorage.removeItem(key));
}
