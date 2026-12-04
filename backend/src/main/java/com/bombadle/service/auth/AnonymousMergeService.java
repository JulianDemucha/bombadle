package com.bombadle.service.auth;

import com.bombadle.entity.AnonymousSession;
import com.bombadle.entity.GuessList;
import com.bombadle.entity.Player;
import com.bombadle.enums.GameMode;
import com.bombadle.service.cache.CacheService;
import com.bombadle.service.game.GuessListService;
import com.bombadle.service.game.ScoreRegistrationService;
import com.bombadle.service.player.AnonymousSessionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AnonymousMergeService {

    private final AnonymousSessionService anonymousSessionService;
    private final GuessListService guessListService;
    private final ScoreRegistrationService scoreRegistrationService;
    private final CacheService cacheService;

    @Transactional
    public void handleAnonymousSessionMerge(Player player, UUID anonymousSessionId, Boolean triggerMerge) {
        if (anonymousSessionId == null || isNullOrFalse(triggerMerge)) {
            return;
        }

        Optional<AnonymousSession> sessionOpt = anonymousSessionService.findById(anonymousSessionId);
        if (sessionOpt.isEmpty()) {
            return;
        }

        AnonymousSession session = sessionOpt.get();

        if (session.getGuessLists() == null || session.getGuessLists().isEmpty()) {
            deleteSession(session);
            return;
        }

        session.getGuessLists().forEach(anonGuessList -> {
            GameMode gameMode = anonGuessList.getGameMode();
            var attempts = anonGuessList.getGuesses();

            if (player.hasGuessedToday(gameMode)) {
                return;
            }

            if (attempts == null || attempts.isEmpty()) {
                return;
            }

            boolean isCorrect = attempts.getLast().isCorrect();

            // Guesses made earlier today while logged in are kept, so the tries count covers every attempt.
            GuessList guessList = guessListService.findByPlayerAndGameModeOrElseCreateNew(player, gameMode);
            guessList.addGuesses(attempts);
            guessListService.save(guessList);
            cacheService.evictCacheEntry("guess-list", player.getId() + "-" + gameMode);

            if (isCorrect) {
                scoreRegistrationService.registerPlayerWinWithTimestamp(
                        player.getId(),
                        guessList.getGuesses().size(),
                        gameMode,
                        session.getScoreTimestamps().get(gameMode)
                );
            }
        });

        deleteSession(session);
    }

    private void deleteSession(AnonymousSession session) {
        if (session.getCompletedModesToday() != null) {
            session.getCompletedModesToday()
                    .forEach(gameMode -> cacheService.evictCacheEntry("today-solvers", gameMode.name()));
        }
        anonymousSessionService.delete(session);
    }

    private boolean isNullOrFalse(Boolean b) {
        return !Boolean.TRUE.equals(b);
    }
}