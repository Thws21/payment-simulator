package vn.acq.simulator.submission.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

public final class CanonicalCommand {
    private final String commandType;
    private final String requestHash;
    public CanonicalCommand(String commandType,UUID targetId,Map<String,Object> body) {
        if(!Set.of("CREATE_TRANSACTION","CREATE_REVERSAL","RECORD_CASH_RESULT").contains(commandType)) throw new IllegalArgumentException("Unknown command");
        this.commandType=commandType;
        try {
            var json=new ObjectMapper().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
            String path=switch(commandType) {
                case "CREATE_TRANSACTION" -> "/transactions";
                case "CREATE_REVERSAL" -> "/transactions/"+Objects.requireNonNull(targetId)+"/reversals";
                default -> "/transactions/"+Objects.requireNonNull(targetId)+"/cash-result";
            };
            requestHash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(Map.of("commandType",commandType,"path",path,"body",body))));
        } catch(Exception error) { throw new IllegalArgumentException("Cannot canonicalize command"); }
    }
    public String commandType() { return commandType; }
    public String requestHash() { return requestHash; }
    static long lockKey(UUID actor,UUID key) {
        try { return ByteBuffer.wrap(MessageDigest.getInstance("SHA-256").digest((actor+":"+key).getBytes(StandardCharsets.US_ASCII))).getLong(); }
        catch(java.security.NoSuchAlgorithmException error) { throw new IllegalStateException("SHA-256 unavailable"); }
    }
    @Override public String toString() { return "CanonicalCommand[type="+commandType+"]"; }
}
