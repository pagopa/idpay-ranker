package it.gov.pagopa.ranker.strategy;

import it.gov.pagopa.ranker.domain.dto.TransactionInProgressDTO;
import it.gov.pagopa.ranker.domain.model.InitiativeCounters;
import it.gov.pagopa.ranker.enums.PreallocationStatus;
import it.gov.pagopa.ranker.enums.SyncTrxStatus;
import it.gov.pagopa.ranker.repository.InitiativeCountersPreallocationsRepository;
import it.gov.pagopa.ranker.repository.InitiativeCountersRepository;
import it.gov.pagopa.utils.InitiativeCountersUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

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


}
