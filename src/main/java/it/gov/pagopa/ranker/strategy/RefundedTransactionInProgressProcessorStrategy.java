package it.gov.pagopa.ranker.strategy;

import it.gov.pagopa.ranker.domain.dto.TransactionInProgressDTO;
import it.gov.pagopa.ranker.domain.model.InitiativeCountersPreallocations;
import it.gov.pagopa.ranker.enums.PreallocationStatus;
import it.gov.pagopa.ranker.enums.SyncTrxStatus;
import it.gov.pagopa.ranker.repository.InitiativeCountersPreallocationsRepository;
import it.gov.pagopa.ranker.repository.InitiativeCountersRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

import static it.gov.pagopa.utils.InitiativeCountersUtils.computePreallocationId;
import static it.gov.pagopa.utils.CommonConstants.ZONEID;

@Slf4j
@Service
public class RefundedTransactionInProgressProcessorStrategy implements TransactionInProgressProcessorStrategy {

    private final InitiativeCountersPreallocationsRepository initiativeCountersPreallocationsRepository;
    private final InitiativeCountersRepository initiativeCountersRepository;

    public RefundedTransactionInProgressProcessorStrategy(
            InitiativeCountersPreallocationsRepository initiativeCountersPreallocationsRepository, InitiativeCountersRepository initiativeCountersRepository) {
        this.initiativeCountersPreallocationsRepository = initiativeCountersPreallocationsRepository;
        this.initiativeCountersRepository = initiativeCountersRepository;
    }

    @Override
    public SyncTrxStatus getProcessedStatus() {
        return SyncTrxStatus.REFUNDED;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void processTransaction(TransactionInProgressDTO transactionInProgress) {
        log.info("[RefundedTransactionInProgressProcessor] Starting refund handling process for transaction {}", transactionInProgress.getId());
        String transactionInProgressId = transactionInProgress.getId();
        String preallocationId = computePreallocationId(transactionInProgress);

        LocalDateTime eventDate = resolveEventDate(transactionInProgress);
        if (eventDate == null) {
            log.warn("[RefundedTransactionInProgressProcessor] received event without trxDate/updateDate for id {}, skipping to avoid cross-attempt replay",
                    transactionInProgressId);
            return;
        }

        boolean partial = "TRANSACTION_PARTIAL_REVERSAL".equals(transactionInProgress.getEventType());
        String destination = transactionInProgress.getReversalDestination();
        if (partial || "CITIZEN".equals(destination)) {
            if (!"CITIZEN".equals(destination)) {
                throw new IllegalArgumentException("Invalid citizen reversal destination");
            }
            restoreCitizenReservation(transactionInProgress, preallocationId, eventDate, partial);
            return;
        }
        if (destination != null && !"INITIATIVE".equals(destination)) {
            throw new IllegalArgumentException("Invalid reversal destination");
        }
        Long refundedAmount = destination == null ? transactionInProgress.getRewardCents()
                : transactionInProgress.getReversalAmountCents();
        if (destination != null && (refundedAmount == null || refundedAmount <= 0)) {
            throw new IllegalArgumentException("Invalid reversal amount");
        }

        if (!initiativeCountersPreallocationsRepository.findByIdAndStatusAndEventAfterEnqueuedThenUpdateStatus(
                preallocationId, PreallocationStatus.CAPTURED, eventDate, PreallocationStatus.REFUNDED)) {
            log.warn("[RefundedTransactionInProgressProcessor] received event for a transaction having initiative {}" +
                    " and user {} that does not exist in the initiative preallocation or already processed, will not update counter",
                    transactionInProgress.getInitiativeId(), transactionInProgress.getUserId());
        } else {
            try {
                initiativeCountersRepository.updateCounterForRefunded(
                        transactionInProgress.getInitiativeId(),
                        refundedAmount);

                log.info("[RefundedTransactionInProgressProcessor] Refund processed successfully for transaction {}", transactionInProgressId);

            } catch (Exception e) {
                log.error("[RefundedTransactionInProgressProcessor] Error attempting to " +
                          "alter initiativeCounters given id {} initiativeId {} and userId {}",
                        transactionInProgressId,
                        transactionInProgress.getInitiativeId(),
                        transactionInProgress.getUserId(),
                        e
                );
                throw e;
            }
        }

    }

    private LocalDateTime resolveEventDate(TransactionInProgressDTO transactionInProgress) {
        if (transactionInProgress.getTrxDate() != null) {
            return transactionInProgress.getTrxDate().atZoneSameInstant(ZONEID).toLocalDateTime();
        }
        return transactionInProgress.getUpdateDate();
    }

    private void restoreCitizenReservation(TransactionInProgressDTO transaction, String preallocationId, LocalDateTime eventDate, boolean partial) {
        Long amount = transaction.getReversalAmountCents();
        if (amount == null || amount <= 0) {
            throw new IllegalArgumentException("Invalid reversal amount");
        }
        String reversalKey = transaction.getId() + (partial ? ":PARTIAL" : ":TOTAL");
        InitiativeCountersPreallocations preallocation = initiativeCountersPreallocationsRepository.findById(preallocationId)
                .orElseThrow(() -> new IllegalStateException("Citizen reversal requires an existing preallocation"));
        if (preallocation.getEnqueuedTime() != null && eventDate.isBefore(preallocation.getEnqueuedTime())) {
            return;
        }
        if (preallocation.getProcessedReversals() != null && preallocation.getProcessedReversals().contains(reversalKey)) {
            return;
        }
        if (preallocation.getStatus() != PreallocationStatus.PREALLOCATED
                && preallocation.getStatus() != PreallocationStatus.CAPTURED) {
            throw new IllegalStateException("Citizen reversal requires a preallocated or captured reservation");
        }
        boolean captureRecorded = preallocation.getProcessedCaptures() != null
                && preallocation.getProcessedCaptures().contains(transaction.getId());
        boolean previousPartial = preallocation.getProcessedReversals() != null
                && preallocation.getProcessedReversals().contains(transaction.getId() + ":PARTIAL");
        if (preallocation.getStatus() == PreallocationStatus.PREALLOCATED && !captureRecorded && !previousPartial) {
            throw new IllegalStateException("Capture must be processed before restoring the citizen reservation");
        }
        if (!initiativeCountersPreallocationsRepository.markCitizenReversal(preallocationId, reversalKey, eventDate)) {
            throw new IllegalStateException("Citizen reversal preallocation changed during processing");
        }
        if (initiativeCountersRepository.restoreCitizenReservation(transaction.getInitiativeId(), amount) == null) {
            throw new IllegalStateException("Insufficient spent initiative budget for reversal");
        }
    }

}
