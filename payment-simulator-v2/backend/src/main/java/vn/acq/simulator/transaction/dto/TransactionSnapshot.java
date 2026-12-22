package vn.acq.simulator.transaction.dto;

import vn.acq.simulator.common.security.UserSummary;
import vn.acq.simulator.terminal.dto.TerminalSnapshot;
import vn.acq.simulator.card.dto.TestCardReference;

public record TransactionSnapshot(UserSummary requestedBy,TerminalSnapshot terminal,TestCardReference card,Settings settings) {
    public record Settings(String profile,String acquirerId,int responseTimeoutMs) {}
}
