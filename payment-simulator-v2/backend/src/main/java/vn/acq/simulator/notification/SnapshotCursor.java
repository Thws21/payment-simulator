package vn.acq.simulator.notification;
import java.math.BigInteger;
import java.util.*;
/** Per-socket stale suppression; browser GET/WS merge still belongs to frontend Task12/13. */
public final class SnapshotCursor {
    private final Map<UUID,BigInteger> transactions=new HashMap<>();
    private String runtime;private BigInteger sequence;private final Set<String> retired=new HashSet<>();
    public synchronized boolean transaction(UUID id,String eventId) {
        BigInteger next=number(eventId),previous=transactions.get(id);if(previous!=null && next.compareTo(previous)<=0)return false;transactions.put(id,next);return true;
    }
    public synchronized boolean connection(String runtimeId,String value) {
        UUID.fromString(runtimeId);BigInteger next=number(value);
        if(retired.contains(runtimeId))return false;
        if(!runtimeId.equals(runtime)) {if(runtime!=null)retired.add(runtime);runtime=runtimeId;sequence=next;return true;}
        if(next.compareTo(sequence)<=0)return false;sequence=next;return true;
    }
    private BigInteger number(String value) {if(value==null || !value.matches("[0-9]{1,100}"))throw new IllegalArgumentException("Invalid sequence");return new BigInteger(value);}
}
