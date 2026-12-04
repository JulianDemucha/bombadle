import { useCallback, useRef, useState } from 'react';
import { clearAnonymousProgress, hasAnyAnonymousWonFlag } from '../../api/anonymousProgress.js';

// Generous max-age so the cookie survives the OAuth round-trip to Google and back.
const MERGE_COOKIE_MAX_AGE_SECONDS = 300;

function armMerge() {
    document.cookie = `TRIGGER_MERGE=true; path=/; max-age=${MERGE_COOKIE_MAX_AGE_SECONDS}; SameSite=Lax; Secure`;
}

// Drops a cookie armed by an earlier "Yes" whose login attempt failed, so a later "No" is respected.
function disarmMerge() {
    document.cookie = 'TRIGGER_MERGE=; path=/; max-age=0; SameSite=Lax; Secure';
}

/**
 * Smart hook for the anonymous-session merge prompt. Intercepts a login/register/OAuth attempt:
 * if the visitor has won at least one mode while anonymous (and has not declined this session),
 * it opens a confirmation modal before letting the attempt proceed.
 *
 * Usage in a page:
 *   const merge = useAnonymousMergePrompt();
 *   const onSubmit = () => merge.requestAuth((withMerge) => doLogin());
 *   <MergePrompt isOpen={merge.isOpen} onConfirm={merge.confirm} onDecline={merge.decline} />
 */
export default function useAnonymousMergePrompt() {
    const [isOpen, setIsOpen] = useState(false);

    // Ephemeral "declined" state: reset naturally on page reload, never persisted.
    const declinedRef = useRef(false);
    const proceedRef = useRef(null);

    const requestAuth = useCallback((proceed) => {
        if (!hasAnyAnonymousWonFlag() || declinedRef.current) {
            disarmMerge();
            proceed(false);
            return;
        }
        proceedRef.current = proceed;
        setIsOpen(true);
    }, []);

    const runPending = useCallback((withMerge) => {
        const proceed = proceedRef.current;
        proceedRef.current = null;
        setIsOpen(false);
        if (proceed) proceed(withMerge);
    }, []);

    const confirm = useCallback(() => {
        armMerge();
        runPending(true);
    }, [runPending]);

    const decline = useCallback(() => {
        // Don't ask again until the page is reloaded; "Yes" deliberately does not set this,
        // so a failed login attempt re-prompts on the next try.
        declinedRef.current = true;
        disarmMerge();
        runPending(false);
    }, [runPending]);

    return {
        isOpen,
        requestAuth,
        confirm,
        decline,
        clearAnonymousProgress,
    };
}
