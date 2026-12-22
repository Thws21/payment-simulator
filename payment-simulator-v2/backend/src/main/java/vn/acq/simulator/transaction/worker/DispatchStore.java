package vn.acq.simulator.transaction.worker;

import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.acq.simulator.common.persistence.StoredJson;
import vn.acq.simulator.transaction.entity.Transaction;
import vn.acq.simulator.transaction.dto.*;
import vn.acq.simulator.integration.iso8583.codec.IsoMessage;
import vn.acq.simulator.integration.iso8583.dto.*;

@Service
@Transactional(readOnly=true)
public class DispatchStore {
    public record DispatchData(UUID cardId,TransactionWireContext context) {}
    private final EntityManager em;
    public DispatchStore(EntityManager em) {this.em=em;}
    public List<UUID> accepted() {
        return em.createQuery("select p.id from TransactionProcessing p,TransactionResult r where p.id=r.id and p.deliveryStatus='ACCEPTED' and p.dispatchToken is null and r.reviewStatus='NONE' order by p.acceptedAt,p.id",UUID.class).setMaxResults(32).getResultList();
    }
    public List<UUID> recoverable() {return em.createQuery("select p.id from TransactionProcessing p where p.deliveryStatus in ('ACCEPTED','SENDING','WAITING_RESPONSE') order by p.id",UUID.class).getResultList();}
    public List<UUID> due(Instant now) {return em.createQuery("select p.id from TransactionProcessing p where p.deliveryStatus in ('SENDING','WAITING_RESPONSE','SENT_UNKNOWN') and p.responseDeadlineAt<=:now order by p.responseDeadlineAt,p.id",UUID.class).setParameter("now",now).setMaxResults(100).getResultList();}
    public DispatchData load(UUID id) {
        Transaction t=em.find(Transaction.class,id);if(t==null)throw new IllegalArgumentException("Transaction absent");
        var snapshot=StoredJson.read(t.getTransactionSnapshot(),TransactionSnapshot.class);
        var selected=new LinkedHashMap<String,Object>();for(String key:List.of("profile","acquirerId","stan","rrn","mti","processingCode","transmissionDateTime","localTime","localDate","responseTimeoutMs"))selected.put(key,t.getIsoContext().get(key));
        var context=StoredJson.read(selected,IsoContextView.class);
        return new DispatchData(t.getTestCardId(),new TransactionWireContext(t.getTransactionType(),t.getAmountMinor(),context,snapshot.terminal(),wireFields(t,"originalFields"),wireFields(t,"originalResponseFields")));
    }
    private Map<Integer,String> wireFields(Transaction t,String name) {
        var fields=new TreeMap<Integer,String>();Object saved=t.getIsoContext().get(name);
        if(saved instanceof Map<?,?> values)values.forEach((key,value)->fields.put(Integer.parseInt(key.toString()),value.toString()));return fields;
    }
    public List<RequestContext> match(IsoMessage message) {
        StringBuilder query=new StringBuilder("select t from Transaction t where function('jsonb_extract_path_text',t.isoContext,'responseProof','expectedMti')=:mti");
        for(int n:new int[]{7,11,32,37,41})query.append(" and function('jsonb_extract_path_text',t.isoContext,'responseProof','echoes','").append(n).append("')=:v").append(n);
        var q=em.createQuery(query.toString(),Transaction.class).setParameter("mti",message.mti());
        for(int n:new int[]{7,11,32,37,41})q.setParameter("v"+n,message.text(n));
        return q.setMaxResults(2).getResultList().stream().map(t->ResponseProof.read(t.getIsoContext())).toList();
    }
}
