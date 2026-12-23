package it.gov.pagopa.ranker.service.transaction;

import it.gov.pagopa.ranker.connector.event.consumer.BaseKafkaConsumer;
import it.gov.pagopa.ranker.domain.dto.TransactionInProgressDTO;
import it.gov.pagopa.ranker.enums.SyncTrxStatus;
import it.gov.pagopa.ranker.exception.UnmanagedStrategyException;
import it.gov.pagopa.ranker.strategy.TransactionInProgressProcessorStrategyFactory;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.messaging.Message;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.util.Set;

import static it.gov.pagopa.utils.CommonUtils.sanitizeString;

@Service
@Slf4j
public class TransactionServiceImpl extends BaseKafkaConsumer implements TransactionService {

    private final ObjectMapper objectMapper;
    private final TransactionErrorNotifierService transactionErrorNotifierService;
    private final TransactionInProgressProcessorStrategyFactory transactionInProgressProcessorStrategyFactory;
    private final Validator validator;

    public TransactionServiceImpl(
            ObjectMapper objectMapper,
            TransactionErrorNotifierService transactionErrorNotifierService,
            TransactionInProgressProcessorStrategyFactory transactionInProgressProcessorStrategyFactory,
            Validator validator, @Value("${spring.application.name}") String applicationName) {
        super(applicationName);
        this.objectMapper = objectMapper;
        this.transactionErrorNotifierService = transactionErrorNotifierService;
        this.transactionInProgressProcessorStrategyFactory = transactionInProgressProcessorStrategyFactory;
        this.validator = validator;
    }

    @Override
    protected void process(Message<String> message) {
        TransactionInProgressDTO transactionInProgressDTO = null;

        try {

            transactionInProgressDTO = objectMapper.readValue(message.getPayload(), TransactionInProgressDTO.class);

            log.debug("[TRANSACTION_PROCESS][RECEIVED_MESSAGE] Received Transaction in Progress: trx {} with status {}",
                    transactionInProgressDTO.getId(), transactionInProgressDTO.getStatus());

            Set<ConstraintViolation<TransactionInProgressDTO>> constraintValidators =
                    validator.validate(transactionInProgressDTO);
            if (!constraintValidators.isEmpty()) {
                throw new ConstraintViolationException(constraintValidators);
            }

        } catch (JacksonException _) {
            log.error("[TRANSACTION_PROCESS][RECEIVED_MESSAGE][{}] Unable to map message to TransactionInProgress: {}",
                    getFlowName(), sanitizeString(message.getPayload()));
            return;
        } catch (ConstraintViolationException constraintViolationException) {
            assert transactionInProgressDTO != null;
            log.error("[PROCESS_TRX_EH] Encountered violations for received transaction with id {}",
                    transactionInProgressDTO.getId());
            notifyError(message, false, constraintViolationException);
            return;
        }

        try {
            SyncTrxStatus strategyStatus = "TRANSACTION_PARTIAL_REVERSAL".equals(transactionInProgressDTO.getEventType())
                    ? SyncTrxStatus.REFUNDED : transactionInProgressDTO.getStatus();
            transactionInProgressProcessorStrategyFactory.getStrategy(strategyStatus)
                    .processTransaction(transactionInProgressDTO);
        } catch (UnmanagedStrategyException _) {
            log.debug("[PROCESS_TRX_EH] Unmanaged status {}", transactionInProgressDTO.getStatus());
        } catch (Exception e) {
            notifyError(message, true, e);
        }
    }

    private void notifyError(Message<String> transactionInProgressDTO, Boolean retry, Exception e) {
        try {
            transactionErrorNotifierService.notifyExpiredTransaction(
                    transactionInProgressDTO,
                    e.getMessage(), retry, e
            );
            log.info("Failed Transaction Event Processing: {}", e.getMessage(), e);
        } catch (Exception cryptException) {
            log.error("Exception on Processing Transaction: Unable to save unparsable data to error", cryptException);
        }
    }

    protected String getFlowName() {
        return "PROCESS_TRANSACTION_EH";
    }

}
