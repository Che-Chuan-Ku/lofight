package com.crowdsiege.api.repository;

import com.crowdsiege.api.model.Player;
import com.crowdsiege.api.model.PlayerKind;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PlayerRepository extends JpaRepository<Player, Long> {

    @Query(value = "SELECT nextval('players_id_seq')", nativeQuery = true)
    Long nextId();

    long countByPlayerKind(PlayerKind playerKind);
}
