package com.bombadle.entity;

import com.bombadle.dto.GuessAttempt;
import com.bombadle.enums.GameMode;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "guess_list", uniqueConstraints = {
        @UniqueConstraint(name = "uc_guesslist_player_mode", columnNames = {"player_id", "game_mode"})
})
@Getter
@AllArgsConstructor(access = AccessLevel.PROTECTED)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Builder
public class GuessList {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "player_id")
    private Player player;

    @Builder.Default
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private List<GuessAttempt> guesses = new ArrayList<>();

    @Enumerated(EnumType.STRING)
    @Column(name = "game_mode")
    private GameMode gameMode;

    public GuessList(Player player) {
        this.player = player;
        this.guesses = new ArrayList<>();
    }

    public void addGuess(GuessAttempt attempt) {
        // Replacing the field with a new instance (not mutating in-place) is required so
        // Hibernate's ImmutableMutabilityPlan dirty checker sees a changed reference and
        // emits the UPDATE for the jsonb guesses column. In-place add() leaves snapshot == current.
        List<GuessAttempt> updated = this.guesses == null ? new ArrayList<>() : new ArrayList<>(this.guesses);
        updated.add(attempt);
        this.guesses = updated;
    }

    public void addGuesses(List<GuessAttempt> attempts) {
        // Same reason as addGuess: replace, don't addAll() in-place, to force dirty detection.
        List<GuessAttempt> updated = this.guesses == null ? new ArrayList<>() : new ArrayList<>(this.guesses);
        updated.addAll(attempts);
        this.guesses = updated;
    }
}