package dev.pacto.ledger;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import dev.pacto.ledger.repository.LedgerAccountRepository;

@Component
public class LedgerAccountLocker {

        private final LedgerAccountRepository accountRepository;

        public LedgerAccountLocker(
                LedgerAccountRepository accountRepository) {

                this.accountRepository = accountRepository;
        }

        @Transactional(propagation = Propagation.MANDATORY)
        public Map<UUID, LedgerAccount> lockAccounts(
                Collection<UUID> accountIds) {

                List<UUID> orderedIds = List.copyOf(accountIds)
                        .stream()
                        .distinct()
                        .sorted()
                        .toList();

                if (orderedIds.isEmpty()) {

                throw new IllegalArgumentException(
                        "At least one ledger account is required");
                }

                Map<UUID, LedgerAccount> accounts =
                        new LinkedHashMap<>();

                for (UUID accountId : orderedIds) {

                LedgerAccount account = accountRepository
                        .findByIdForUpdate(accountId)
                        .orElseThrow(() ->
                                new IllegalArgumentException(
                                        "Ledger account not found: "
                                                + accountId));

                accounts.put(accountId, account);
                }

                return Collections.unmodifiableMap(accounts);
        }
}