package it.gov.pagopa.ranker.repository;

import it.gov.pagopa.ranker.domain.model.InitiativeCountersPreallocations;
import it.gov.pagopa.ranker.enums.PreallocationStatus;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.LocalDateTime;
import java.time.ZoneId;


public class InitiativeCountersPreallocationsRepositoryExtImpl implements InitiativeCountersPreallocationsRepositoryExt {

    private static final ZoneId EUROPE_ROME_ZONE_ID = ZoneId.of("Europe/Rome");

    private final MongoTemplate mongoTemplate;

    public InitiativeCountersPreallocationsRepositoryExtImpl(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    @Override
    public boolean findByIdAndStatusThenUpdateStatus(String id, PreallocationStatus currentStatus, PreallocationStatus newStatus) {
        InitiativeCountersPreallocations initiativeCountersPreallocations = mongoTemplate.findAndModify(
                Query.query(
                        Criteria.where(InitiativeCountersPreallocations.Fields.id).is(id)
                                .and(InitiativeCountersPreallocations.Fields.status).is(currentStatus)),
                new Update()
                        .set(InitiativeCountersPreallocations.Fields.status, newStatus)
                        .set(InitiativeCountersPreallocations.Fields.updateDate, LocalDateTime.now(EUROPE_ROME_ZONE_ID)),
                FindAndModifyOptions.options().returnNew(true),
                InitiativeCountersPreallocations.class);
        return initiativeCountersPreallocations != null;
    }

    @Override
    public boolean findByIdAndStatusAndEventAfterEnqueuedThenUpdateStatus(String id, PreallocationStatus currentStatus, LocalDateTime eventDate, PreallocationStatus newStatus) {
        Criteria matchingAttemptCriteria = new Criteria().orOperator(
                Criteria.where(InitiativeCountersPreallocations.Fields.enqueuedTime).is(null),
                Criteria.where(InitiativeCountersPreallocations.Fields.enqueuedTime).lte(eventDate)
        );

        InitiativeCountersPreallocations initiativeCountersPreallocations = mongoTemplate.findAndModify(
                Query.query(
                        Criteria.where(InitiativeCountersPreallocations.Fields.id).is(id)
                                .and(InitiativeCountersPreallocations.Fields.status).is(currentStatus)
                                .andOperator(matchingAttemptCriteria)
                ),
                new Update()
                        .set(InitiativeCountersPreallocations.Fields.status, newStatus)
                        .set(InitiativeCountersPreallocations.Fields.updateDate, LocalDateTime.now(EUROPE_ROME_ZONE_ID)),
                FindAndModifyOptions.options().returnNew(true),
                InitiativeCountersPreallocations.class);
        return initiativeCountersPreallocations != null;
    }

    @Override
    public boolean markCitizenReversal(String id, String reversalKey, LocalDateTime eventDate) {
        Criteria matchingAttemptCriteria = new Criteria().orOperator(
                Criteria.where(InitiativeCountersPreallocations.Fields.enqueuedTime).is(null),
                Criteria.where(InitiativeCountersPreallocations.Fields.enqueuedTime).lte(eventDate));
        InitiativeCountersPreallocations updated = mongoTemplate.findAndModify(Query.query(
                        Criteria.where(InitiativeCountersPreallocations.Fields.id).is(id)
                                .and(InitiativeCountersPreallocations.Fields.status).in(PreallocationStatus.PREALLOCATED, PreallocationStatus.CAPTURED)
                                .and(InitiativeCountersPreallocations.Fields.processedReversals).ne(reversalKey)
                                .andOperator(matchingAttemptCriteria)),
                new Update().addToSet(InitiativeCountersPreallocations.Fields.processedReversals, reversalKey)
                        .set(InitiativeCountersPreallocations.Fields.status, PreallocationStatus.PREALLOCATED)
                        .set(InitiativeCountersPreallocations.Fields.updateDate, LocalDateTime.now(EUROPE_ROME_ZONE_ID)),
                FindAndModifyOptions.options().returnNew(true), InitiativeCountersPreallocations.class);
        return updated != null;
    }

    @Override
    public boolean markCapturedTransaction(String id, String transactionId) {
        InitiativeCountersPreallocations updated = mongoTemplate.findAndModify(Query.query(
                        Criteria.where(InitiativeCountersPreallocations.Fields.id).is(id)
                                .and(InitiativeCountersPreallocations.Fields.status).is(PreallocationStatus.PREALLOCATED)
                                .and(InitiativeCountersPreallocations.Fields.processedCaptures).ne(transactionId)
                                .and(InitiativeCountersPreallocations.Fields.processedReversals)
                                .nin(transactionId + ":PARTIAL", transactionId + ":TOTAL")),
                new Update().addToSet(InitiativeCountersPreallocations.Fields.processedCaptures, transactionId)
                        .set(InitiativeCountersPreallocations.Fields.status, PreallocationStatus.CAPTURED)
                        .set(InitiativeCountersPreallocations.Fields.updateDate, LocalDateTime.now(EUROPE_ROME_ZONE_ID)),
                FindAndModifyOptions.options().returnNew(true), InitiativeCountersPreallocations.class);
        return updated != null;
    }
}
