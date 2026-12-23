package it.gov.pagopa.ranker.domain.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

@Data
@EqualsAndHashCode(callSuper = true)
@AllArgsConstructor
@NoArgsConstructor
@SuperBuilder
public class RewardCounters extends Counters {
    private boolean exhaustedBudget;
    private Long initiativeBudgetCents;
    private long version;
    /** Total captured on the beneficiary budget; missing when Payment does not own the budget */
    private Long capturedCents;
    /** Unspent budget returned to the initiative */
    private Long releasedCents;
}
