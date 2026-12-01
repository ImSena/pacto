package dev.pacto.challenge.repository;

import dev.pacto.challenge.Challenge;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ChallengeRepository
        extends Repository<Challenge, UUID> {

    <S extends Challenge> S save(S challenge);

    Optional<Challenge> findById(UUID id);

    @Query("""
            SELECT c
            FROM Challenge c
            WHERE c.creatorId = :userId
               OR c.inviteeId = :userId
            ORDER BY c.createdAt DESC, c.id DESC
            """)
    List<Challenge> findByParticipantId(
            @Param("userId") UUID userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT c
            FROM Challenge c
            WHERE c.id = :id
            """)
    Optional<Challenge> findByIdForUpdate(
            @Param("id") UUID id);
}