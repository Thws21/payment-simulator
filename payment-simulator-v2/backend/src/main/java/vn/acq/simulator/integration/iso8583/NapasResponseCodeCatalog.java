package vn.acq.simulator.integration.iso8583;

import java.io.InputStream;
import java.util.*;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import vn.acq.simulator.integration.iso8583.dto.OutcomeMapping;
import vn.acq.simulator.transaction.port.ValidatedResponse.Outcome;

/** DE39 catalog riêng; không dùng HTTP/API response catalog hoặc tự gán issuer origin. */
@Component
public final class NapasResponseCodeCatalog {
    public record Alias(String description,String action,String source) {}
    public record Entry(String code,String description,String action,String source,Set<String> applicableMtis,List<Alias> aliases) {
        public Entry { applicableMtis=Set.copyOf(applicableMtis);aliases=List.copyOf(aliases); }
    }
    private final Map<String,Entry> entries;
    private final int mainRows,compatibilityRows;
    public NapasResponseCodeCatalog() {
        try(InputStream input=getClass().getResourceAsStream("/contract/napas-response-codes.yml")) {
            if(input==null)throw new IllegalArgumentException();
            var options=new LoaderOptions();options.setAllowDuplicateKeys(false);
            Map<?,?> root=new Yaml(new SafeConstructor(options)).load(input);
            var main=new LinkedHashMap<String,Entry>();var compat=new LinkedHashMap<String,Alias>();int m=0,c=0;
            for(Object value:(List<?>)root.get("rows")) {
                var row=(Map<?,?>)value;String code=text(row,"code"),kind=text(row,"kind");
                if(!code.matches("[0-9]{2}"))throw new IllegalArgumentException();
                var alias=new Alias(text(row,"description"),text(row,"action"),text(row,"source"));
                var mtis=new HashSet<String>();for(Object mt:(List<?>)row.get("mtis"))mtis.add(mt.toString());
                if(!Set.of("0210","0430").containsAll(mtis))throw new IllegalArgumentException();
                if(kind.equals("main")) {
                    if(main.putIfAbsent(code,new Entry(code,alias.description(),alias.action(),alias.source(),mtis,List.of()))!=null)throw new IllegalArgumentException();m++;
                } else if(kind.equals("compatibility") && mtis.isEmpty()) {
                    if(compat.putIfAbsent(code,alias)!=null)throw new IllegalArgumentException();c++;
                } else throw new IllegalArgumentException();
            }
            compat.forEach((code,alias)->main.compute(code,(key,entry)->entry==null?
                new Entry(code,alias.description(),alias.action(),alias.source(),Set.of(),List.of(alias)):
                new Entry(code,entry.description(),entry.action(),entry.source(),entry.applicableMtis(),List.of(alias))));
            if(m!=38 || c!=28 || main.size()!=61)throw new IllegalArgumentException();
            entries=Collections.unmodifiableMap(main);mainRows=m;compatibilityRows=c;
        } catch(Exception invalid) { throw new IllegalStateException("NAPAS_RESPONSE_CATALOG_INVALID"); }
    }
    private String text(Map<?,?> row,String key) { String value=(String)row.get(key);if(value==null || value.isBlank())throw new IllegalArgumentException();return value; }
    public Collection<Entry> entries() { return entries.values(); }
    public Entry entry(String code) { return entries.get(code); }
    public int mainRowCount() { return mainRows; }
    public int compatibilityRowCount() { return compatibilityRows; }
    public OutcomeMapping resolve(String mti,String code) {
        Entry entry=entries.get(code);Outcome outcome=Outcome.UNKNOWN;
        if(entry!=null && entry.applicableMtis().contains(mti)) {
            if(mti.equals("0210"))outcome=code.equals("00")?Outcome.APPROVED:Outcome.DECLINED;
            else if(mti.equals("0430"))outcome=code.equals("00")?Outcome.ACKNOWLEDGED:code.equals("94")?Outcome.REJECTED:Outcome.UNKNOWN;
        }
        return new OutcomeMapping(code,entry==null?"Mã phản hồi chưa xác định":entry.description(),entry==null?"UNKNOWN":entry.action(),entry==null?"UNCONFIRMED":entry.source(),outcome);
    }
}
