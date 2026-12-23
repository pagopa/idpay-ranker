package it.gov.pagopa.ranker.repository;

import it.gov.pagopa.ranker.domain.model.InitiativeCountersPreallocations;
import it.gov.pagopa.ranker.enums.PreallocationStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.LocalDateTime;
import org.mockito.ArgumentCaptor;
import org.bson.Document;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;


@ExtendWith(MockitoExtension.class)
class InitiativeCountersPreallocationsRepositoryExtImplTest  {


    @Mock
    private MongoTemplate mongoTemplate;

    private InitiativeCountersPreallocationsRepositoryExtImpl repository;

    @BeforeEach
    void setUp() {
        repository = new InitiativeCountersPreallocationsRepositoryExtImpl(mongoTemplate);
    }

    @Test
    void citizenReversalReopensCapturedReservationAndRecordsOperationAtomically() {
        when(mongoTemplate.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(InitiativeCountersPreallocations.class))).thenReturn(new InitiativeCountersPreallocations());
        assertTrue(repository.markCitizenReversal("reservation", "trx:TOTAL", LocalDateTime.now()));
        ArgumentCaptor<Query> query = ArgumentCaptor.forClass(Query.class);
        ArgumentCaptor<Update> update = ArgumentCaptor.forClass(Update.class);
        verify(mongoTemplate).findAndModify(query.capture(), update.capture(), any(FindAndModifyOptions.class),
                eq(InitiativeCountersPreallocations.class));
        Document statusFilter = (Document) query.getValue().getQueryObject().get("status");
        assertEquals(java.util.List.of(PreallocationStatus.PREALLOCATED, PreallocationStatus.CAPTURED), statusFilter.get("$in"));
        Document set = (Document) update.getValue().getUpdateObject().get("$set");
        assertEquals(PreallocationStatus.PREALLOCATED, set.get("status"));
        assertEquals("trx:TOTAL", ((Document) update.getValue().getUpdateObject().get("$addToSet")).get("processedReversals"));
    }

    @Test
    void captureGuardExcludesAlreadyProcessedOrReversedTransaction() {
        when(mongoTemplate.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(InitiativeCountersPreallocations.class))).thenReturn(null);
        assertFalse(repository.markCapturedTransaction("reservation", "trx"));
        ArgumentCaptor<Query> query = ArgumentCaptor.forClass(Query.class);
        verify(mongoTemplate).findAndModify(query.capture(), any(Update.class), any(FindAndModifyOptions.class),
                eq(InitiativeCountersPreallocations.class));
        Document filter = query.getValue().getQueryObject();
        assertEquals("trx", ((Document) filter.get("processedCaptures")).get("$ne"));
        assertEquals(java.util.List.of("trx:PARTIAL", "trx:TOTAL"), ((Document) filter.get("processedReversals")).get("$nin"));
    }
    @Test
    void findByIdAndStatusThenUpdateStatus() {

        InitiativeCountersPreallocations expected = new InitiativeCountersPreallocations();

        when(mongoTemplate.findAndModify(
                any(Query.class),
                any(Update.class),
                any(FindAndModifyOptions.class),
                eq(InitiativeCountersPreallocations.class)
        )).thenReturn(expected);

        boolean result = repository.findByIdAndStatusThenUpdateStatus(
                "initiative1",
                PreallocationStatus.PREALLOCATED,
                PreallocationStatus.CAPTURED
        );

        assertTrue(result);

        verify(mongoTemplate, times(1)).findAndModify(
                any(Query.class),
                any(Update.class),
                any(FindAndModifyOptions.class),
                eq(InitiativeCountersPreallocations.class)
        );
    }

    @Test
    void findByIdAndStatusThenUpdateStatusShouldReturnFalseWhenNoDocumentMatches() {
        when(mongoTemplate.findAndModify(
                any(Query.class),
                any(Update.class),
                any(FindAndModifyOptions.class),
                eq(InitiativeCountersPreallocations.class)
        )).thenReturn(null);

        boolean result = repository.findByIdAndStatusThenUpdateStatus(
                "initiative1",
                PreallocationStatus.CAPTURED,
                PreallocationStatus.REFUNDED
        );

        assertFalse(result);
    }

    @Test
    void findByIdAndStatusAndEventAfterEnqueuedThenUpdateStatusShouldReturnTrue() {
        InitiativeCountersPreallocations expected = new InitiativeCountersPreallocations();
        when(mongoTemplate.findAndModify(
                any(Query.class),
                any(Update.class),
                any(FindAndModifyOptions.class),
                eq(InitiativeCountersPreallocations.class)
        )).thenReturn(expected);

        boolean result = repository.findByIdAndStatusAndEventAfterEnqueuedThenUpdateStatus(
                "initiative1",
                PreallocationStatus.CAPTURED,
                LocalDateTime.of(2026, 1, 1, 10, 0),
                PreallocationStatus.REFUNDED
        );

        assertTrue(result);
    }

    @Test
    void findByIdAndStatusAndEventAfterEnqueuedThenUpdateStatusShouldReturnFalseWhenNoDocumentMatches() {
        when(mongoTemplate.findAndModify(
                any(Query.class),
                any(Update.class),
                any(FindAndModifyOptions.class),
                eq(InitiativeCountersPreallocations.class)
        )).thenReturn(null);

        boolean result = repository.findByIdAndStatusAndEventAfterEnqueuedThenUpdateStatus(
                "initiative1",
                PreallocationStatus.PREALLOCATED,
                LocalDateTime.of(2026, 1, 1, 10, 0),
                PreallocationStatus.EXPIRED
        );

        assertFalse(result);
    }
}
