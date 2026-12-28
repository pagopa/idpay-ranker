package it.gov.pagopa.ranker.strategy;

import it.gov.pagopa.ranker.domain.dto.Reward;
import it.gov.pagopa.ranker.domain.dto.TransactionInProgressDTO;
import it.gov.pagopa.ranker.domain.model.InitiativeCountersPreallocations;
import it.gov.pagopa.ranker.domain.model.RewardCounters;
import it.gov.pagopa.ranker.enums.PreallocationStatus;
import it.gov.pagopa.ranker.enums.SyncTrxStatus;
import it.gov.pagopa.ranker.repository.InitiativeCountersPreallocationsRepository;
import it.gov.pagopa.ranker.repository.InitiativeCountersRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;

import static it.gov.pagopa.utils.CommonConstants.ZONEID;
import static it.gov.pagopa.utils.InitiativeCountersUtils.computePreallocationId;

@Slf4j
@Service
public class CapturedTransactionInProgressProcessorStrategy implements TransactionInProgressProcessorStrategy {
    private final InitiativeCountersPreallocationsRepository initiativeCountersPreallocationsRepository;
    private final InitiativeCountersRepository initiativeCountersRepository;

    public CapturedTransactionInProgressProcessorStrategy(
            InitiativeCountersPreallocationsRepository initiativeCountersPreallocationsRepository, 
            InitiativeCountersRepository initiativeCountersRepository) {
        this.initiativeCountersPreallocationsRepository = initiativeCountersPreallocationsRepository;
        this.initiativeCountersRepository = initiativeCountersRepository;
    }

    @Override
    public SyncTrxStatus getProcessedStatus() {
        return SyncTrxStatus.CAPTURED;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void processTransaction(TransactionInProgressDTO transactionInProgress) {
        try {
            RewardCounters budget = extractBudget(transactionInProgress);
            boolean updated = budget != null
                    ? accountBudget(transactionInProgress, budget)
                    : accountWholeVoucher(transactionInProgress);

            if (updated) {
                log.info("[CapturedTransactionInProgressProcessor] Updated counter for captured transaction {}",
                        transactionInProgress.getId());
            } else {
                log.warn("[CapturedTransactionInProgressProcessor] received event for a transaction having initiative {}" +
                                " and user {} that does not exist in the initiative preallocation or already processed, will not update counter",
                        transactionInProgress.getInitiativeId(), transactionInProgress.getUserId());
            }
        } catch (Exception e) {
            log.error("[CapturedTransactionInProgressProcessor] Error attempting to " +
                            "alter initiativeCounters given id {} initiativeId {} and userId {}",
                    transactionInProgress.getId(),
                    transactionInProgress.getInitiativeId(),
                    transactionInProgress.getUserId(),
                    e
            );
            throw e;
        }
    }

    /** Budget totals published by Payment, or null when the channel does not provide them */
    private static RewardCounters extractBudget(TransactionInProgressDTO transactionInProgress) {
        return Optional.ofNullable(transactionInProgress.getRewards())
                .map(rewards -> rewards.get(transactionInProgress.getInitiativeId()))
                .map(Reward::getCounters)
                .filter(counters -> counters.getCapturedCents() != null && counters.getReleasedCents() != null)
                .orElse(null);
    }

    /** Payment sends absolute totals: only the difference from the last ones applied is accounted */
    private boolean accountBudget(TransactionInProgressDTO transactionInProgress, RewardCounters budget) {
        InitiativeCountersPreallocations preallocation = initiativeCountersPreallocationsRepository
                .findById(computePreallocationId(transactionInProgress))
                .filter(existing -> existing.getStatus() == PreallocationStatus.PREALLOCATED
                        && existing.getBudgetVersion() < budget.getVersion())
                .orElse(null);
        if (preallocation == null) {
            return false;
        }

        long spentCents = budget.getCapturedCents() - preallocation.getCapturedCents();
        long releasedCents = budget.getReleasedCents() - preallocation.getReleasedCents();

        preallocation.setBudgetVersion(budget.getVersion());
        preallocation.setCapturedCents(budget.getCapturedCents());
        preallocation.setReleasedCents(budget.getReleasedCents());
        preallocation.setUpdateDate(LocalDateTime.now(ZONEID));
        if (budget.getCapturedCents() + budget.getReleasedCents() >= preallocation.getPreallocatedAmountCents()) {
            preallocation.setStatus(PreallocationStatus.CAPTURED);
        }
        initiativeCountersPreallocationsRepository.save(preallocation);
        initiativeCountersRepository.updateCounterForCaptured(
                transactionInProgress.getInitiativeId(), spentCents, spentCents + releasedCents);
        return true;
    }

    private boolean accountWholeVoucher(TransactionInProgressDTO transactionInProgress) {
        if (!initiativeCountersPreallocationsRepository.findByIdAndStatusThenUpdateStatus(
                computePreallocationId(transactionInProgress),
                PreallocationStatus.PREALLOCATED,
                PreallocationStatus.CAPTURED)) {
            return false;
        }
        initiativeCountersRepository.updateCounterForCaptured(
                transactionInProgress.getInitiativeId(),
                transactionInProgress.getRewardCents(),
                transactionInProgress.getVoucherAmountCents());
        return true;
    }

}
