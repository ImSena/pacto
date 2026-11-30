package dev.pacto.ledger.repository;

import dev.pacto.ledger.LedgerAccount;
import dev.pacto.ledger.LedgerAccountType;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LedgerAccountRepository
        extends Repository<LedgerAccount, UUID> {

        <L extends LedgerAccount> L save(L account);

        Optional<LedgerAccount> findById(UUID id);

        Optional<LedgerAccount> findByTypeAndWalletIdIsNull(
                LedgerAccountType type);

        Optional<LedgerAccount> findByWalletIdAndType(
                UUID walletId,
                LedgerAccountType type);

        Optional<LedgerAccount> findByChallengeIdAndWalletIdAndType(
                UUID challengeId,
                UUID walletId,
                LedgerAccountType type);

        @Lock(LockModeType.PESSIMISTIC_WRITE)
        @Query("""
                SELECT a
                FROM LedgerAccount a
                WHERE a.id = :id
                """)
        Optional<LedgerAccount> findByIdForUpdate(
                @Param("id") UUID id);

        @Query("""
                SELECT a.id
                FROM LedgerAccount a
                WHERE a.walletId = :walletId
                AND a.type = :type
                """)
        Optional<UUID> findIdByWalletIdAndType(
                @Param("walletId") UUID walletId,
                @Param("type") LedgerAccountType type);

        @Query("""
                SELECT a.id
                FROM LedgerAccount a
                WHERE a.challengeId = :challengeId
                AND a.walletId = :walletId
                AND a.type = :type
                """)
        Optional<UUID> findIdByChallengeIdAndWalletIdAndType(
                @Param("challengeId") UUID challengeId,
                @Param("walletId") UUID walletId,
                @Param("type") LedgerAccountType type);

        @Query("""
                SELECT
                a.type AS accountType,
                SUM(a.balance) AS total
                FROM LedgerAccount a
                WHERE a.walletId = :walletId
                GROUP BY a.type
                """)
        List<BalanceByType> findBalancesByWalletId(
                @Param("walletId") UUID walletId);

        interface BalanceByType {

        LedgerAccountType getAccountType();

        Long getTotal();
        }
}