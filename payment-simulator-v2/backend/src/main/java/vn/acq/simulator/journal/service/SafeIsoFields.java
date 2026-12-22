package vn.acq.simulator.journal.service;

import java.util.*;

public final class SafeIsoFields {
    private SafeIsoFields() {}
    public static Map<String,String> redact(Map<String,?> fields) {
        var safe=new TreeMap<String,String>(Comparator.comparingInt(Integer::parseInt));
        if(fields==null) return safe;
        fields.forEach((key,value) -> {
            if(!key.matches("[1-9][0-9]{0,2}") || Integer.parseInt(key)>128 || !(value instanceof String text)) return;
            if(Set.of("52","53","55","64","128").contains(key)) return;
            if("2".equals(key)) {
                safe.put(key,text.matches("[0-9]{12,19}")?"*".repeat(text.length()-4)+text.substring(text.length()-4):text.matches("\\*+[0-9]{4}")?text:"[REDACTED]");
            } else safe.put(key,Set.of("35","36","45").contains(key)?"[REDACTED]":text);
        });
        return Collections.unmodifiableMap(safe);
    }
    public static Map<String,Object> eventDetails(Map<String,?> details) {
        Set<String> allowed=Set.of("deliveryStatus","businessOutcome","cashOutcome","reversalOutcome","reviewStatus","reasonCode","result","errorCode","late","parseStatus","messageId","reviewId","action","reason","originalTransactionId","reversalTransactionId");
        var safe=new LinkedHashMap<String,Object>();
        details.forEach((key,value) -> { if(allowed.contains(key) && (value instanceof String || value instanceof Boolean)) safe.put(key,value); });
        return safe;
    }
}
