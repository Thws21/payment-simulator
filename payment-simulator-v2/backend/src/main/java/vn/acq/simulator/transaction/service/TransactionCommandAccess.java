package vn.acq.simulator.transaction.service;
import java.util.UUID;
import jakarta.persistence.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import vn.acq.simulator.common.api.ApiException;
import vn.acq.simulator.common.security.Actor;
import vn.acq.simulator.transaction.entity.*;
import vn.acq.simulator.user.service.UserAccessService;
@Service
@Transactional(propagation=Propagation.MANDATORY)
public class TransactionCommandAccess {
    private final EntityManager em;private final UserAccessService users;
    public TransactionCommandAccess(EntityManager em,UserAccessService users) {this.em=em;this.users=users;}
    public Transaction readable(Actor actor,UUID id,boolean lock) {
        boolean admin=users.requireActive(actor.id()).isAdmin();
        var query=em.createQuery("select t from Transaction t where t.id=:id"+(admin?"":" and t.requestedBy=:actor"),Transaction.class).setParameter("id",id);
        if(!admin)query.setParameter("actor",actor.id());if(lock)query.setLockMode(LockModeType.PESSIMISTIC_WRITE);
        return query.getResultStream().findFirst().orElseThrow(()->new ApiException("TRANSACTION_NOT_FOUND"));
    }
    public UUID child(UUID id) {return em.createQuery("select t.id from Transaction t where t.originalTransactionId=:id",UUID.class).setParameter("id",id).getResultStream().findFirst().orElse(null);}
    public TransactionProcessing processing(UUID id) {return em.find(TransactionProcessing.class,id);}
    public TransactionResult result(UUID id) {return em.find(TransactionResult.class,id);}
}
