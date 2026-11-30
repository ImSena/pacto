
package dev.pacto.ledger;

import dev.pacto.ledger.repository.LedgerAccountRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.dao.CannotAcquireLockException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class LedgerAccountLockerTest {

    private static final UUID ACCOUNT_A = UUID.fromString(
            "10000000-0000-0000-0000-000000000001");

    private static final UUID ACCOUNT_B = UUID.fromString(
            "20000000-0000-0000-0000-000000000002");

    private static final UUID ACCOUNT_C = UUID.fromString(
            "30000000-0000-0000-0000-000000000003");

    @Mock
    private LedgerAccountRepository accountRepository;

    @Mock
    private LedgerAccount accountA;

    @Mock
    private LedgerAccount accountB;

    @Mock
    private LedgerAccount accountC;

    private LedgerAccountLocker locker;

    @BeforeEach
    void setUp() {

        locker = new LedgerAccountLocker(accountRepository);
    }

    @Test
    void shouldAcquireLocksInAscendingUuidOrder() {

        stubAllAccounts();

        Map<UUID, LedgerAccount> result =
                locker.lockAccounts(
                        List.of(
                                ACCOUNT_C,
                                ACCOUNT_A,
                                ACCOUNT_B));

        InOrder order = inOrder(accountRepository);

        order.verify(accountRepository)
                .findByIdForUpdate(ACCOUNT_A);

        order.verify(accountRepository)
                .findByIdForUpdate(ACCOUNT_B);

        order.verify(accountRepository)
                .findByIdForUpdate(ACCOUNT_C);

        verifyNoMoreInteractions(accountRepository);

        assertEquals(
                List.of(ACCOUNT_A, ACCOUNT_B, ACCOUNT_C),
                new ArrayList<>(result.keySet()));

        assertSame(accountA, result.get(ACCOUNT_A));
        assertSame(accountB, result.get(ACCOUNT_B));
        assertSame(accountC, result.get(ACCOUNT_C));
    }

    @Test
    void shouldAcquireSameLockOrderRegardlessOfInputOrder() {

        stubAllAccounts();

        locker.lockAccounts(
                List.of(ACCOUNT_A, ACCOUNT_B, ACCOUNT_C));

        locker.lockAccounts(
                List.of(ACCOUNT_C, ACCOUNT_B, ACCOUNT_A));

        InOrder order = inOrder(accountRepository);

        for (int i = 0; i < 2; i++) {

            order.verify(accountRepository)
                    .findByIdForUpdate(ACCOUNT_A);

            order.verify(accountRepository)
                    .findByIdForUpdate(ACCOUNT_B);

            order.verify(accountRepository)
                    .findByIdForUpdate(ACCOUNT_C);
        }

        verifyNoMoreInteractions(accountRepository);
    }

    @Test
    void shouldAcquireEachAccountLockOnlyOnce() {

        when(accountRepository.findByIdForUpdate(ACCOUNT_A))
                .thenReturn(Optional.of(accountA));

        when(accountRepository.findByIdForUpdate(ACCOUNT_B))
                .thenReturn(Optional.of(accountB));

        Map<UUID, LedgerAccount> result =
                locker.lockAccounts(
                        List.of(
                                ACCOUNT_B,
                                ACCOUNT_A,
                                ACCOUNT_B,
                                ACCOUNT_A));

        assertEquals(2, result.size());

        assertEquals(
                List.of(ACCOUNT_A, ACCOUNT_B),
                new ArrayList<>(result.keySet()));

        InOrder order = inOrder(accountRepository);

        order.verify(accountRepository)
                .findByIdForUpdate(ACCOUNT_A);

        order.verify(accountRepository)
                .findByIdForUpdate(ACCOUNT_B);

        verifyNoMoreInteractions(accountRepository);
    }

    @Test
    void shouldLockSingleAccount() {

        when(accountRepository.findByIdForUpdate(ACCOUNT_A))
                .thenReturn(Optional.of(accountA));

        Map<UUID, LedgerAccount> result =
                locker.lockAccounts(List.of(ACCOUNT_A));

        assertEquals(1, result.size());
        assertSame(accountA, result.get(ACCOUNT_A));

        verify(accountRepository)
                .findByIdForUpdate(ACCOUNT_A);

        verifyNoMoreInteractions(accountRepository);
    }

    @Test
    void shouldRejectEmptyAccountCollection() {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> locker.lockAccounts(List.of()));

        assertEquals(
                "At least one ledger account is required",
                exception.getMessage());

        verifyNoInteractions(accountRepository);
    }

    @Test
    void shouldRejectNullAccountCollection() {

        assertThrows(
                NullPointerException.class,
                () -> locker.lockAccounts(null));

        verifyNoInteractions(accountRepository);
    }

    @Test
    void shouldRejectNullAccountIdBeforeAcquiringLocks() {

        List<UUID> accountIds = Arrays.asList(
                ACCOUNT_A,
                null,
                ACCOUNT_B);

        assertThrows(
                NullPointerException.class,
                () -> locker.lockAccounts(accountIds));

        verifyNoInteractions(accountRepository);
    }

    @Test
    void shouldStopAcquiringLocksWhenAccountDoesNotExist() {

        when(accountRepository.findByIdForUpdate(ACCOUNT_A))
                .thenReturn(Optional.of(accountA));

        when(accountRepository.findByIdForUpdate(ACCOUNT_B))
                .thenReturn(Optional.empty());

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> locker.lockAccounts(
                                List.of(
                                        ACCOUNT_C,
                                        ACCOUNT_B,
                                        ACCOUNT_A)));

        assertEquals(
                "Ledger account not found: " + ACCOUNT_B,
                exception.getMessage());

        InOrder order = inOrder(accountRepository);

        order.verify(accountRepository)
                .findByIdForUpdate(ACCOUNT_A);

        order.verify(accountRepository)
                .findByIdForUpdate(ACCOUNT_B);

        verify(accountRepository, never())
                .findByIdForUpdate(ACCOUNT_C);

        verifyNoMoreInteractions(accountRepository);
    }

    @Test
    void shouldPropagateLockAcquisitionFailure() {

        when(accountRepository.findByIdForUpdate(ACCOUNT_A))
                .thenReturn(Optional.of(accountA));

        CannotAcquireLockException expectedException =
                new CannotAcquireLockException(
                        "Unable to acquire account lock");

        when(accountRepository.findByIdForUpdate(ACCOUNT_B))
                .thenThrow(expectedException);

        CannotAcquireLockException actualException =
                assertThrows(
                        CannotAcquireLockException.class,
                        () -> locker.lockAccounts(
                                List.of(
                                        ACCOUNT_C,
                                        ACCOUNT_B,
                                        ACCOUNT_A)));

        assertSame(expectedException, actualException);

        InOrder order = inOrder(accountRepository);

        order.verify(accountRepository)
                .findByIdForUpdate(ACCOUNT_A);

        order.verify(accountRepository)
                .findByIdForUpdate(ACCOUNT_B);

        verify(accountRepository, never())
                .findByIdForUpdate(ACCOUNT_C);

        verifyNoMoreInteractions(accountRepository);
    }

    @Test
    void shouldReturnUnmodifiableAccountMap() {

        when(accountRepository.findByIdForUpdate(ACCOUNT_A))
                .thenReturn(Optional.of(accountA));

        Map<UUID, LedgerAccount> result =
                locker.lockAccounts(List.of(ACCOUNT_A));

        assertThrows(
                UnsupportedOperationException.class,
                () -> result.put(ACCOUNT_B, accountB));

        assertThrows(
                UnsupportedOperationException.class,
                () -> result.remove(ACCOUNT_A));

        assertThrows(
                UnsupportedOperationException.class,
                result::clear);

        assertEquals(1, result.size());
        assertSame(accountA, result.get(ACCOUNT_A));
    }

    private void stubAllAccounts() {

        when(accountRepository.findByIdForUpdate(ACCOUNT_A))
                .thenReturn(Optional.of(accountA));

        when(accountRepository.findByIdForUpdate(ACCOUNT_B))
                .thenReturn(Optional.of(accountB));

        when(accountRepository.findByIdForUpdate(ACCOUNT_C))
                .thenReturn(Optional.of(accountC));
    }
}
