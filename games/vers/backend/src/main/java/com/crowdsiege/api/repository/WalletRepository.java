package com.crowdsiege.api.repository;

import com.crowdsiege.api.model.Game;
import com.crowdsiege.api.model.Wallet;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WalletRepository extends JpaRepository<Wallet, Long> {

    Optional<Wallet> findByPlayerIdAndGame(Long playerId, Game game);

    /**
     * Creates the player's empty wallet of a game when missing; the ver.S one is created with the player row.
     */
    @Modifying(flushAutomatically = true)
    @Query(value = "INSERT INTO wallets (player_id, game, coins, created_by, updated_by) "
            + "VALUES (:playerId, :gameCode, 0, :playerId, :playerId) ON CONFLICT (player_id, game) DO NOTHING",
            nativeQuery = true)
    int ensure(@Param("playerId") Long playerId, @Param("gameCode") short gameCode);

    /**
     * Row lock that serializes one player's wallet-changing requests (INF-A3).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT w FROM Wallet w WHERE w.playerId = :playerId AND w.game = :game")
    Optional<Wallet> lockByPlayerId(@Param("playerId") Long playerId, @Param("game") Game game);

    @Query("SELECT w.coins FROM Wallet w WHERE w.playerId = :playerId AND w.game = :game")
    Optional<Integer> findCoinsByPlayerId(@Param("playerId") Long playerId, @Param("game") Game game);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE Wallet w SET w.coins = w.coins + :amount, w.updatedAt = :now, w.updatedBy = :actorId "
            + "WHERE w.playerId = :playerId AND w.game = :game")
    int credit(@Param("playerId") Long playerId, @Param("game") Game game, @Param("amount") int amount,
               @Param("now") Instant now, @Param("actorId") Long actorId);

    /**
     * Conditional debit (BDY-07): only succeeds when the balance covers the amount.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE Wallet w SET w.coins = w.coins - :amount, w.updatedAt = :now, w.updatedBy = :playerId "
            + "WHERE w.playerId = :playerId AND w.game = :game AND w.coins >= :amount")
    int debitIfSufficient(@Param("playerId") Long playerId, @Param("game") Game game, @Param("amount") int amount,
                          @Param("now") Instant now);
}
