package it.gov.pagopa.ranker.strategy;

import it.gov.pagopa.ranker.domain.dto.Reward;
import it.gov.pagopa.ranker.domain.dto.TransactionInProgressDTO;
import it.gov.pagopa.ranker.domain.model.InitiativeCounters;
import it.gov.pagopa.ranker.domain.model.InitiativeCountersPreallocations;
import it.gov.pagopa.ranker.domain.model.RewardCounters;
import it.gov.pagopa.ranker.enums.PreallocationStatus;
import it.gov.pagopa.ranker.enums.SyncTrxStatus;
import it.gov.pagopa.ranker.repository.InitiativeCountersPreallocationsRepository;
import it.gov.pagopa.ranker.repository.InitiativeCountersRepository;
import it.gov.pagopa.utils.InitiativeCountersUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;
import java.util.Optional;

import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CapturedTransactionInProgressProcessorStrategyTest {

    @Mock
    private InitiativeCountersPreallocationsRepository initiativeCountersPreallocationsRepository;

    @Mock
    private InitiativeCountersRepository initiativeCountersRepositoryMock;

    private CapturedTransactionInProgressProcessorStrategy capturedTransactionInProgressProcessorStrategy;

    @BeforeEach
    void init() {
        Mockito.reset(initiativeCountersRepositoryMock, initiativeCountersRepositoryMock);
        capturedTransactionInProgressProcessorStrategy =
                new CapturedTransactionInProgressProcessorStrategy(
                        initiativeCountersPreallocationsRepository,
                        initiativeCountersRepositoryMock);
    }


    @Test
     void shouldReturnCapturedStatus() {
        Assertions.assertEquals(
                SyncTrxStatus.CAPTURED,
                capturedTransactionInProgressProcessorStrategy.getProcessedStatus()
        );
    }

    @Test
     void shouldExecuteUpdate() {
        TransactionInProgressDTO transactionInProgressDTO = new TransactionInProgressDTO();
        transactionInProgressDTO.setId("ID_1");
        transactionInProgressDTO.setInitiativeId("INIT_1");
        transactionInProgressDTO.setEffectiveAmountCents(1000L);
        transactionInProgressDTO.setVoucherAmountCents(1000L);
        transactionInProgressDTO.setRewardCents(500L);
        transactionInProgressDTO.setUserId("USER_1");
        String preallocationId = InitiativeCountersUtils.computePreallocationId(transactionInProgressDTO);
        when(initiativeCountersPreallocationsRepository.findByIdAndStatusThenUpdateStatus(
                preallocationId,
                PreallocationStatus.PREALLOCATED,
                PreallocationStatus.CAPTURED))
                .thenReturn(true);
        when(initiativeCountersRepositoryMock.updateCounterForCaptured("INIT_1",500L,1000L))
                .thenReturn(new InitiativeCounters());

        Assertions.assertDoesNotThrow(() -> capturedTransactionInProgressProcessorStrategy
                .processTransaction(transactionInProgressDTO));

        verify(initiativeCountersPreallocationsRepository).findByIdAndStatusThenUpdateStatus(
                preallocationId,
                PreallocationStatus.PREALLOCATED,
                PreallocationStatus.CAPTURED);
        verify(initiativeCountersRepositoryMock).updateCounterForCaptured("INIT_1",500L,1000L);
    }

     @Test
     void shouldNotExecuteUpdateWhenPreallocationIsNotFound() {
        TransactionInProgressDTO transactionInProgressDTO = new TransactionInProgressDTO();
        transactionInProgressDTO.setId("ID_1");
        transactionInProgressDTO.setInitiativeId("INIT_1");
        transactionInProgressDTO.setVoucherAmountCents(1000L);
        transactionInProgressDTO.setUserId("USER_1");
        String preallocationId = InitiativeCountersUtils.computePreallocationId(transactionInProgressDTO);
        when(initiativeCountersPreallocationsRepository.findByIdAndStatusThenUpdateStatus(
                preallocationId,
                PreallocationStatus.PREALLOCATED,
                PreallocationStatus.CAPTURED))
                .thenReturn(false);

        Assertions.assertDoesNotThrow(() -> capturedTransactionInProgressProcessorStrategy
                .processTransaction(transactionInProgressDTO));

        verify(initiativeCountersPreallocationsRepository).findByIdAndStatusThenUpdateStatus(
                preallocationId,
                PreallocationStatus.PREALLOCATED,
                PreallocationStatus.CAPTURED);
        verifyNoInteractions(initiativeCountersRepositoryMock);
    }

     @Test
     void shouldBeIdempotentForSameEvent() {
        TransactionInProgressDTO firstEvent = new TransactionInProgressDTO();
        firstEvent.setId("ID_1");
        firstEvent.setInitiativeId("INIT_1");
        firstEvent.setUserId("USER_1");
        firstEvent.setVoucherAmountCents(1000L);
        firstEvent.setRewardCents(1000L);
        TransactionInProgressDTO secondEvent = new TransactionInProgressDTO();
        secondEvent.setId("ID_1");
        secondEvent.setInitiativeId("INIT_1");
        secondEvent.setUserId("USER_1");
        secondEvent.setVoucherAmountCents(2000L);
        secondEvent.setRewardCents(2000L);
        String preallocationId = InitiativeCountersUtils.computePreallocationId(firstEvent);
        when(initiativeCountersPreallocationsRepository.findByIdAndStatusThenUpdateStatus(
                preallocationId,
                PreallocationStatus.PREALLOCATED,
                PreallocationStatus.CAPTURED))
                .thenReturn(true, false);
        
        capturedTransactionInProgressProcessorStrategy.processTransaction(firstEvent);
        capturedTransactionInProgressProcessorStrategy.processTransaction(secondEvent);
        
        verify(initiativeCountersPreallocationsRepository, times(2))
                .findByIdAndStatusThenUpdateStatus(preallocationId, 
                        PreallocationStatus.PREALLOCATED, PreallocationStatus.CAPTURED);
        verify(initiativeCountersRepositoryMock, times(1))
                .updateCounterForCaptured("INIT_1",1000L,1000L);
    }

    @Test
     void shouldThrowExceptionOnCounterUpdateError() {
        TransactionInProgressDTO transactionInProgressDTO = new TransactionInProgressDTO();
        transactionInProgressDTO.setId("ID_1");
        transactionInProgressDTO.setInitiativeId("INIT_1");
        transactionInProgressDTO.setEffectiveAmountCents(1000L);
        transactionInProgressDTO.setVoucherAmountCents(1000L);
        transactionInProgressDTO.setRewardCents(500L);
        transactionInProgressDTO.setUserId("USER_1");
        String preallocationId = InitiativeCountersUtils.computePreallocationId(transactionInProgressDTO);
        when(initiativeCountersPreallocationsRepository.findByIdAndStatusThenUpdateStatus(
                preallocationId,
                PreallocationStatus.PREALLOCATED,
                PreallocationStatus.CAPTURED))
                .thenReturn(true);
        when(initiativeCountersRepositoryMock
                        .updateCounterForCaptured("INIT_1",500L,1000L))
                .thenThrow(new RuntimeException("test"));

        Assertions.assertThrows(Exception.class, () ->
                capturedTransactionInProgressProcessorStrategy.processTransaction(transactionInProgressDTO));

        verify(initiativeCountersRepositoryMock).updateCounterForCaptured("INIT_1",500L,1000L);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            // case, applied captured, event captured, event released, spent, unreserved, status
            "single use, 0, 400, 100, 400, 500, CAPTURED",
            "first purchase, 0, 400, 0, 400, 400, PREALLOCATED",
            "second purchase using the whole budget, 400, 500, 0, 100, 100, CAPTURED",
            "last purchase allowed by a limit of two, 200, 400, 100, 200, 300, CAPTURED",
            "event recovering a lost one, 0, 300, 0, 300, 300, PREALLOCATED"
    })
    void shouldAccountOnlyTheDifferenceFromTheAppliedTotals(String scenario, long applied, long captured, long released,
                                                            long spent, long unreserved, PreallocationStatus status) {
        InitiativeCountersPreallocations preallocation = preallocation(3L, applied);
        when(initiativeCountersPreallocationsRepository.findById("USER_1_INIT_1")).thenReturn(Optional.of(preallocation));

        capturedTransactionInProgressProcessorStrategy.processTransaction(budgetEvent(4L, captured, released));

        verify(initiativeCountersRepositoryMock).updateCounterForCaptured("INIT_1", spent, unreserved);
        verify(initiativeCountersPreallocationsRepository).save(preallocation);
        Assertions.assertEquals(status, preallocation.getStatus());
        Assertions.assertEquals(4L, preallocation.getBudgetVersion());
        Assertions.assertEquals(captured, preallocation.getCapturedCents());
        Assertions.assertEquals(released, preallocation.getReleasedCents());
    }

    @ParameterizedTest
    @CsvSource({"3, PREALLOCATED", "2, PREALLOCATED", "4, CAPTURED", "4, EXPIRED"})
    void shouldIgnoreOutdatedEventsAndClosedPreallocations(long eventVersion, PreallocationStatus status) {
        InitiativeCountersPreallocations preallocation = preallocation(3L, 400L);
        preallocation.setStatus(status);
        when(initiativeCountersPreallocationsRepository.findById("USER_1_INIT_1")).thenReturn(Optional.of(preallocation));

        capturedTransactionInProgressProcessorStrategy.processTransaction(budgetEvent(eventVersion, 500L, 0L));

        verify(initiativeCountersPreallocationsRepository, never()).save(any());
        verifyNoInteractions(initiativeCountersRepositoryMock);
    }

    private static InitiativeCountersPreallocations preallocation(long version, long capturedCents) {
        return InitiativeCountersPreallocations.builder()
                .id("USER_1_INIT_1")
                .status(PreallocationStatus.PREALLOCATED)
                .preallocatedAmountCents(500L)
                .budgetVersion(version)
                .capturedCents(capturedCents)
                .build();
    }

    private static TransactionInProgressDTO budgetEvent(long version, long capturedCents, long releasedCents) {
        Reward reward = new Reward("INIT_1", "ORG_1", 100L);
        reward.setCounters(RewardCounters.builder()
                .version(version)
                .capturedCents(capturedCents)
                .releasedCents(releasedCents)
                .build());
        TransactionInProgressDTO event = new TransactionInProgressDTO();
        event.setId("ID_1");
        event.setInitiativeId("INIT_1");
        event.setUserId("USER_1");
        event.setRewards(Map.of("INIT_1", reward));
        return event;
    }
}
