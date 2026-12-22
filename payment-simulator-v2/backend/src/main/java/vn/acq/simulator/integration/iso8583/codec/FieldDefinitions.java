package vn.acq.simulator.integration.iso8583.codec;

import java.util.*;

// Part II v1.0 §6.1/6.2 và DE53 tại §7.7.1. Không suy đoán các DE chưa được định nghĩa.
public final class FieldDefinitions {
    public enum Kind { N, AN, ANS, TRACK, BINARY }
    public record Field(int number,Kind kind,int maxLength,int prefix,int page,boolean sensitive) {}
    public static final Map<Integer,Field> ALL;
    static {
        Map<Integer,Field> fields=new TreeMap<>();
        add(fields,2,Kind.AN,19,2,27,true);
        int[][] numeric={{3,6,28},{4,12,31},{5,12,31},{6,12,32},{7,10,32},{9,8,33},{10,8,33},
            {11,6,33},{12,6,34},{13,4,34},{14,4,34},{15,4,35},{18,4,35},{19,3,35},{22,3,36},
            {23,3,37},{25,2,38},{26,2,24},{49,3,49},{50,3,49},{51,3,49},{53,16,129},{70,3,60},{90,42,60}};
        for(int[] f:numeric)add(fields,f[0],Kind.N,f[1],0,f[2],f[0]==14||f[0]==53);
        add(fields,32,Kind.N,11,2,38,false);add(fields,35,Kind.TRACK,37,2,39,true);
        add(fields,36,Kind.TRACK,104,3,39,true);add(fields,37,Kind.AN,12,0,39,false);
        add(fields,38,Kind.ANS,6,0,40,false);add(fields,39,Kind.AN,2,0,40,false);
        add(fields,41,Kind.ANS,8,0,41,false);add(fields,42,Kind.ANS,15,0,41,false);
        add(fields,43,Kind.ANS,40,0,41,false);add(fields,45,Kind.ANS,79,2,42,true);
        add(fields,48,Kind.ANS,999,3,42,true);add(fields,52,Kind.AN,16,0,50,true);
        add(fields,54,Kind.ANS,120,3,50,true);add(fields,55,Kind.BINARY,255,3,51,true);
        add(fields,60,Kind.ANS,60,3,57,true);add(fields,62,Kind.ANS,10,2,59,false);
        add(fields,63,Kind.ANS,16,3,60,false);add(fields,100,Kind.N,11,2,61,false);
        add(fields,102,Kind.AN,28,2,61,true);add(fields,103,Kind.AN,28,2,62,true);
        add(fields,104,Kind.ANS,210,3,62,true);add(fields,105,Kind.ANS,999,3,62,true);
        add(fields,120,Kind.ANS,70,3,62,true);add(fields,128,Kind.AN,16,0,63,true);
        ALL=Collections.unmodifiableMap(fields);
    }
    private static void add(Map<Integer,Field> fields,int n,Kind kind,int max,int prefix,int page,boolean sensitive){
        fields.put(n,new Field(n,kind,max,prefix,page,sensitive));
    }
    private FieldDefinitions(){}
}
