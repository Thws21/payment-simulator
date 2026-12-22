package vn.acq.simulator.transaction.service;
import java.time.Instant;
import vn.acq.simulator.transaction.entity.*;
/** Additional eligibility policy for the configured simulator. */
@FunctionalInterface
public interface ReversalPolicy {
    boolean verifiedFor(Transaction original,TransactionProcessing processing,TransactionResult result,Instant requestedAt);
}
