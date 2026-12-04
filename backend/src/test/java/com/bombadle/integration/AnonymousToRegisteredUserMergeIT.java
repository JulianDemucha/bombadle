package com.bombadle.integration;

import com.bombadle.config.CurrentGameStateWrapper;
import com.bombadle.dto.CardField;
import com.bombadle.dto.ClassicGuessAttempt;
import com.bombadle.dto.GuessAttempt;
import com.bombadle.dto.request.AuthenticationRequest;
import com.bombadle.dto.request.RegisterRequest;
import com.bombadle.entity.CharacterCard;
import com.bombadle.entity.GuessList;
import com.bombadle.entity.Player;
import com.bombadle.entity.Score;
import com.bombadle.enums.Affiliation;
import com.bombadle.enums.AvatarImage;
import com.bombadle.enums.Color;
import com.bombadle.enums.GameMode;
import com.bombadle.enums.Gender;
import com.bombadle.enums.MatchType;
import com.bombadle.enums.PlayerAuthProvider;
import com.bombadle.enums.Race;
import com.bombadle.enums.Role;
import com.bombadle.repository.AnonymousSessionRepository;
import com.bombadle.repository.CharacterCardRepository;
import com.bombadle.repository.PlayerRepository;
import com.bombadle.repository.ScoreRepository;
import com.bombadle.service.game.GuessListService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AnonymousToRegisteredUserMergeIT extends BaseIT{

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CharacterCardRepository characterCardRepository;

    @Autowired
    private CurrentGameStateWrapper currentCharacterCardWrapper;

    @Autowired
    private PlayerRepository playerRepository;

    @Autowired
    private ScoreRepository scoreRepository;

    @Autowired
    private AnonymousSessionRepository anonymousSessionRepository;

    @Autowired
    private GuessListService guessListService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private EntityManager entityManager;

    private CharacterCard wrongCard;
    private CharacterCard correctCard;


    @BeforeEach
    void setUp() {
        wrongCard = CharacterCard.builder()
                .name("Michał Głuś")
                .gender(Gender.MALE)
                .race(Race.Kurvinox)
                .alive(true)
                .firstAppearanceEpisode(56)
                .affiliations(Set.of(Affiliation.Kosmici, Affiliation.Gwiezdna_Flota))
                .colors(Set.of(Color.NIEBIESKI))
                .build();
        correctCard = CharacterCard.builder()
                .name("Kapitan Bomba")
                .gender(Gender.MALE)
                .race(Race.Czlowiek)
                .alive(true)
                .firstAppearanceEpisode(1)
                .affiliations(Set.of(Affiliation.Gwiezdna_Flota))
                .colors(Set.of(Color.BIALY))
                .build();

        characterCardRepository.saveAll(List.of(wrongCard, correctCard));
        currentCharacterCardWrapper.set(GameMode.CLASSIC, correctCard);
    }

    @Test
    void anonymousSession_guestRegistersAfterGuessing_mergesDataSuccessfully() throws Exception {
        RegisterRequest registerRequest = RegisterRequest.builder()
                .username("SigmaUserTest")
                .email("integration@test.com")
                .password("SecurePassword123!")
                .build();

        Cookie triggerMergeCookie = new Cookie("TRIGGER_MERGE", "true");

        String csrfToken = "sigma-csrf-token-123";
        Cookie csrfCookie = new Cookie("XSRF-TOKEN", csrfToken);

        MvcResult firstGuessResult = mockMvc.perform(post("/api/card-guessing/classic/guess/" + wrongCard.getId())
                        .cookie(csrfCookie)
                        .header("X-XSRF-TOKEN", csrfToken))
                .andExpect(status().isOk())
                .andReturn();

        Cookie anonSessionCookie = firstGuessResult.getResponse().getCookie("ANON_SESSION_ID");
        assertNotNull(anonSessionCookie);
        String sessionId = anonSessionCookie.getValue();

        mockMvc.perform(post("/api/card-guessing/classic/guess/" + correctCard.getId())
                        .cookie(anonSessionCookie, csrfCookie)
                        .header("X-XSRF-TOKEN", csrfToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.correct").value(true));

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(registerRequest))
                        .cookie(anonSessionCookie, triggerMergeCookie, csrfCookie)
                        .header("X-XSRF-TOKEN", csrfToken))
                .andExpect(status().isOk())
                .andExpect(cookie().maxAge("ANON_SESSION_ID", 0))
                .andExpect(cookie().maxAge("TRIGGER_MERGE", 0));

        Player savedPlayer = playerRepository.findByEmail("integration@test.com").orElse(null);
        assertNotNull(savedPlayer);
        assertEquals("sigmausertest", savedPlayer.getLogin());
        assertEquals("SigmaUserTest", savedPlayer.getDisplayName());
        assertEquals("integration@test.com", savedPlayer.getEmail());

        List<Score> playerScores = scoreRepository.findAll();
        assertEquals(1, playerScores.size());

        Score mergedScore = playerScores.getFirst();
        assertEquals(savedPlayer.getId(), mergedScore.getPlayer().getId());
        assertEquals(2, mergedScore.getNumberOfTries());
        assertEquals(GameMode.CLASSIC, mergedScore.getGameMode());
        assertNotNull(mergedScore.getScoreTimestamp());

        boolean sessionExists = anonymousSessionRepository.existsById(UUID.fromString(sessionId));
        assertFalse(sessionExists);
    }

    @Test
    void anonymousSession_playerWithGuessListInProgressLogsIn_appendsGuessesAndRegistersScore() throws Exception {
        Player player = playerRepository.save(Player.builder()
                .login("inprogressplayer")
                .displayName("InProgressPlayer")
                .email("inprogress@test.com")
                .passwordHash(passwordEncoder.encode("SecurePassword123!"))
                .role(Role.ROLE_USER)
                .createdAt(Instant.now())
                .avatarImage(AvatarImage.AVATAR_DEFAULT)
                .authProvider(PlayerAuthProvider.LOCAL)
                .emailVerified(true)
                .build());

        guessListService.save(GuessList.builder()
                .player(player)
                .gameMode(GameMode.CLASSIC)
                .guesses(List.of(ClassicGuessAttempt.builder()
                        .name(new CardField<>(wrongCard.getName(), MatchType.NOT_MATCH))
                        .build()))
                .build());

        AuthenticationRequest authRequest = AuthenticationRequest.builder()
                .email("inprogress@test.com")
                .password("SecurePassword123!")
                .build();

        Cookie triggerMergeCookie = new Cookie("TRIGGER_MERGE", "true");

        String csrfToken = "sigma-csrf-token-123";
        Cookie csrfCookie = new Cookie("XSRF-TOKEN", csrfToken);

        MvcResult guessResult = mockMvc.perform(post("/api/card-guessing/classic/guess/" + correctCard.getId())
                        .cookie(csrfCookie)
                        .header("X-XSRF-TOKEN", csrfToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.correct").value(true))
                .andReturn();

        Cookie anonSessionCookie = guessResult.getResponse().getCookie("ANON_SESSION_ID");
        assertNotNull(anonSessionCookie);

        mockMvc.perform(post("/api/auth/authenticate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(authRequest))
                        .cookie(anonSessionCookie, triggerMergeCookie, csrfCookie)
                        .header("X-XSRF-TOKEN", csrfToken))
                .andExpect(status().isOk())
                .andExpect(cookie().maxAge("ANON_SESSION_ID", 0))
                .andExpect(cookie().maxAge("TRIGGER_MERGE", 0));

        entityManager.flush();
        entityManager.clear();

        List<GuessAttempt> mergedGuesses = guessListService.findByPlayerAndGameModeOrElseCreateNew(player, GameMode.CLASSIC)
                .getGuesses();
        assertEquals(2, mergedGuesses.size());
        assertTrue(mergedGuesses.getLast().isCorrect());

        Player mergedPlayer = playerRepository.findById(player.getId()).orElseThrow();
        assertTrue(mergedPlayer.hasGuessedToday(GameMode.CLASSIC));
        assertEquals(1, mergedPlayer.getCurrentStreak());

        List<Score> playerScores = scoreRepository.findAll();
        assertEquals(1, playerScores.size());
        assertEquals(player.getId(), playerScores.getFirst().getPlayer().getId());
        assertEquals(2, playerScores.getFirst().getNumberOfTries());

        assertFalse(anonymousSessionRepository.existsById(UUID.fromString(anonSessionCookie.getValue())));
    }
}