package it.gov.pagopa.ranker.strategy;

import it.gov.pagopa.ranker.domain.dto.TransactionInProgressDTO;
import it.gov.pagopa.ranker.domain.model.InitiativeCounters;
import it.gov.pagopa.ranker.domain.model.InitiativeCountersPreallocations;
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
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.Set;

import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RefundedTransactionInProgressProcessorStrategyTest {

    @Mock
    private InitiativeCountersPreallocationsRepository initiativeCountersPreallocationsRepository;

    @Mock
    private InitiativeCountersRepository initiativeCountersRepositoryMock;

    private RefundedTransactionInProgressProcessorStrategy refundedTransactionInProgressProcessorStrategy;

    @BeforeEach
    void init() {
        Mockito.reset(initiativeCountersRepositoryMock, initiativeCountersRepositoryMock);
        refundedTransactionInProgressProcessorStrategy =
                new RefundedTransactionInProgressProcessorStrategy(
                        initiativeCountersPreallocationsRepository,
                        initiativeCountersRepositoryMock);
    }

    @Test
    void shouldReturnCapturedStatus() {
        Assertions.assertEquals(
                SyncTrxStatus.REFUNDED,
                refundedTransactionInProgressProcessorStrategy.getProcessedStatus()
        );
    }

    @ParameterizedTest
    @EnumSource(value = PreallocationStatus.class, names = {"PREALLOCATED", "CAPTURED"})
    void partialReversalRestoresReservationOnlyOnce(PreallocationStatus currentStatus) {
        LocalDateTime eventDate = LocalDateTime.of(2026, 12, 20, 12, 0);
        TransactionInProgressDTO transaction = TransactionInProgressDTO.builder().id("trx")
                .initiativeId("initiative").userId("user").status(SyncTrxStatus.CAPTURED)
                .updateDate(eventDate)
                .eventType("TRANSACTION_PARTIAL_REVERSAL").reversalDestination("CITIZEN")
                .reversalAmountCents(4000L).build();
        String preallocationId = InitiativeCountersUtils.computePreallocationId(transaction);
        InitiativeCountersPreallocations open = InitiativeCountersPreallocations.builder()
                .status(currentStatus).processedCaptures(Set.of("trx")).build();
        InitiativeCountersPreallocations processed = InitiativeCountersPreallocations.builder()
                .status(PreallocationStatus.PREALLOCATED).processedReversals(Set.of("trx:PARTIAL")).build();
        when(initiativeCountersPreallocationsRepository.findById(preallocationId))
                .thenReturn(Optional.of(open), Optional.of(processed));
        when(initiativeCountersPreallocationsRepository.markCitizenReversal(preallocationId, "trx:PARTIAL", eventDate))
                .thenReturn(true);
        when(initiativeCountersRepositoryMock.restoreCitizenReservation("initiative", 4000L))
                .thenReturn(new InitiativeCounters());
        refundedTransactionInProgressProcessorStrategy.processTransaction(transaction);
        refundedTransactionInProgressProcessorStrategy.processTransaction(transaction);
        verify(initiativeCountersRepositoryMock).restoreCitizenReservation("initiative", 4000L);
        verify(initiativeCountersPreallocationsRepository, never()).deleteById(anyString());
    }

    @Test
    void totalCitizenReversalReopensCapturedReservationAndDoesNotReleaseToInitiative() {
        LocalDateTime eventDate = LocalDateTime.of(2026, 12, 20, 12, 0);
        TransactionInProgressDTO transaction = TransactionInProgressDTO.builder().id("trx")
                .initiativeId("initiative").userId("user").status(SyncTrxStatus.REFUNDED)
                .updateDate(eventDate).reversalDestination("CITIZEN").reversalAmountCents(10000L).build();
        String preallocationId = InitiativeCountersUtils.computePreallocationId(transaction);
        when(initiativeCountersPreallocationsRepository.findById(preallocationId)).thenReturn(Optional.of(
                InitiativeCountersPreallocations.builder().status(PreallocationStatus.CAPTURED).build()));
        when(initiativeCountersPreallocationsRepository.markCitizenReversal(preallocationId, "trx:TOTAL", eventDate)).thenReturn(true);
        when(initiativeCountersRepositoryMock.restoreCitizenReservation("initiative", 10000L)).thenReturn(new InitiativeCounters());

        refundedTransactionInProgressProcessorStrategy.processTransaction(transaction);

        verify(initiativeCountersRepositoryMock).restoreCitizenReservation("initiative", 10000L);
        verify(initiativeCountersRepositoryMock, never()).updateCounterForRefunded(anyString(), anyLong());
    }

    @Test
    void shouldRetryReversalWhenCaptureHasNotBeenProcessed() {
        LocalDateTime eventDate = LocalDateTime.of(2026, 12, 20, 12, 0);
        TransactionInProgressDTO transaction = TransactionInProgressDTO.builder().id("trx")
                .initiativeId("initiative").userId("user").status(SyncTrxStatus.REFUNDED)
                .updateDate(eventDate).reversalDestination("CITIZEN").reversalAmountCents(4000L).build();
        String preallocationId = InitiativeCountersUtils.computePreallocationId(transaction);
        when(initiativeCountersPreallocationsRepository.findById(preallocationId)).thenReturn(Optional.of(
                InitiativeCountersPreallocations.builder().status(PreallocationStatus.PREALLOCATED).build()));
        Assertions.assertThrows(IllegalStateException.class, () -> refundedTransactionInProgressProcessorStrategy.processTransaction(transaction));
        verifyNoInteractions(initiativeCountersRepositoryMock);
        verify(initiativeCountersPreallocationsRepository, never()).markCitizenReversal(anyString(), anyString(), any());
    }

    @Test
    void shouldExecuteUpdateIfValid() {
        TransactionInProgressDTO transactionInProgressDTO = new TransactionInProgressDTO();
        transactionInProgressDTO.setId("ID_1");
        transactionInProgressDTO.setInitiativeId("INIT_1");
        transactionInProgressDTO.setEffectiveAmountCents(1000L);
        transactionInProgressDTO.setVoucherAmountCents(1000L);
        transactionInProgressDTO.setRewardCents(500L);
        transactionInProgressDTO.setUserId("USER_1");
        transactionInProgressDTO.setUpdateDate(LocalDateTime.of(2026, 1, 1, 10, 0));
        String preallocationId = InitiativeCountersUtils.computePreallocationId(transactionInProgressDTO);
        when(initiativeCountersPreallocationsRepository.findByIdAndStatusAndEventAfterEnqueuedThenUpdateStatus(
                preallocationId,
                PreallocationStatus.CAPTURED,
                LocalDateTime.of(2026, 1, 1, 10, 0),
                PreallocationStatus.REFUNDED))
                .thenReturn(true);
        when(initiativeCountersRepositoryMock.updateCounterForRefunded("INIT_1",500L))
                .thenReturn(new InitiativeCounters());
        Assertions.assertDoesNotThrow(() -> refundedTransactionInProgressProcessorStrategy
                .processTransaction(transactionInProgressDTO));
        verify(initiativeCountersPreallocationsRepository).findByIdAndStatusAndEventAfterEnqueuedThenUpdateStatus(
                preallocationId,
                PreallocationStatus.CAPTURED,
                LocalDateTime.of(2026, 1, 1, 10, 0),
                PreallocationStatus.REFUNDED);
        verify(initiativeCountersRepositoryMock).updateCounterForRefunded("INIT_1",500L);

    }

    @Test
    void shouldSkipCitizenReversalFromPreviousEnrollment() {
        LocalDateTime eventDate = LocalDateTime.of(2026, 12, 20, 12, 0);
        TransactionInProgressDTO transaction = TransactionInProgressDTO.builder().id("trx")
                .initiativeId("initiative").userId("user").status(SyncTrxStatus.CAPTURED)
                .updateDate(eventDate).eventType("TRANSACTION_PARTIAL_REVERSAL")
                .reversalDestination("CITIZEN").reversalAmountCents(4000L).build();
        String preallocationId = InitiativeCountersUtils.computePreallocationId(transaction);
        InitiativeCountersPreallocations open = InitiativeCountersPreallocations.builder()
                .status(PreallocationStatus.PREALLOCATED).enqueuedTime(eventDate.plusDays(1)).build();
        when(initiativeCountersPreallocationsRepository.findById(preallocationId)).thenReturn(Optional.of(open));

        refundedTransactionInProgressProcessorStrategy.processTransaction(transaction);

        verifyNoInteractions(initiativeCountersRepositoryMock);
        verify(initiativeCountersPreallocationsRepository, never()).markCitizenReversal(anyString(), anyString(), any());
    }

    @Test
    void shouldNotExecuteUpdateIfPreallocationIsNotMapped() {
        TransactionInProgressDTO transactionInProgressDTO = new TransactionInProgressDTO();
        transactionInProgressDTO.setId("ID_1");
        transactionInProgressDTO.setInitiativeId("INIT_1");
        transactionInProgressDTO.setVoucherAmountCents(1000L);
        transactionInProgressDTO.setUserId("USER_1");
        transactionInProgressDTO.setUpdateDate(LocalDateTime.of(2026, 1, 1, 10, 0));
        String preallocationId = InitiativeCountersUtils.computePreallocationId(transactionInProgressDTO);
        when(initiativeCountersPreallocationsRepository.findByIdAndStatusAndEventAfterEnqueuedThenUpdateStatus(
                preallocationId,
                PreallocationStatus.CAPTURED,
                LocalDateTime.of(2026, 1, 1, 10, 0),
                PreallocationStatus.REFUNDED))
                .thenReturn(false);
        Assertions.assertDoesNotThrow(() -> refundedTransactionInProgressProcessorStrategy
                .processTransaction(transactionInProgressDTO));
        verify(initiativeCountersPreallocationsRepository).findByIdAndStatusAndEventAfterEnqueuedThenUpdateStatus(
                preallocationId,
                PreallocationStatus.CAPTURED,
                LocalDateTime.of(2026, 1, 1, 10, 0),
                PreallocationStatus.REFUNDED);
        verifyNoInteractions(initiativeCountersRepositoryMock);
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
        transactionInProgressDTO.setUpdateDate(LocalDateTime.of(2026, 1, 1, 10, 0));
        String preallocationId = InitiativeCountersUtils.computePreallocationId(transactionInProgressDTO);
        when(initiativeCountersPreallocationsRepository.findByIdAndStatusAndEventAfterEnqueuedThenUpdateStatus(
                preallocationId,
                PreallocationStatus.CAPTURED,
                LocalDateTime.of(2026, 1, 1, 10, 0),
                PreallocationStatus.REFUNDED))
                .thenReturn(true);
        when(initiativeCountersRepositoryMock.updateCounterForRefunded("INIT_1",500L))
                .thenThrow(new RuntimeException("test"));
        Assertions.assertThrows(Exception.class, () ->
                refundedTransactionInProgressProcessorStrategy.processTransaction(transactionInProgressDTO));
        verify(initiativeCountersPreallocationsRepository).findByIdAndStatusAndEventAfterEnqueuedThenUpdateStatus(
                preallocationId,
                PreallocationStatus.CAPTURED,
                LocalDateTime.of(2026, 1, 1, 10, 0),
                PreallocationStatus.REFUNDED);
        verify(initiativeCountersRepositoryMock).updateCounterForRefunded("INIT_1",500L);
    }

    @Test
    void shouldSkipEventWithoutTrxDateAndUpdateDate() {
        TransactionInProgressDTO transactionInProgressDTO = new TransactionInProgressDTO();
        transactionInProgressDTO.setId("ID_1");
        transactionInProgressDTO.setInitiativeId("INIT_1");
        transactionInProgressDTO.setUserId("USER_1");

        Assertions.assertDoesNotThrow(() -> refundedTransactionInProgressProcessorStrategy.processTransaction(transactionInProgressDTO));

        verifyNoInteractions(initiativeCountersPreallocationsRepository, initiativeCountersRepositoryMock);
    }

}
