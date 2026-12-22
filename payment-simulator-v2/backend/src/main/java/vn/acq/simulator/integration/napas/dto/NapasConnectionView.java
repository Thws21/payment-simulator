package vn.acq.simulator.integration.napas.dto;

import java.time.Instant;
import java.util.UUID;

public record NapasConnectionView(String status,String host,int port,int responseTimeoutMs,String profile,Instant connectedAt,
    Instant disconnectedAt,String lastError,Instant checkedAt,boolean signedOn,boolean ready,String blockedReason,UUID runtimeId,String connectionSequence) {}
