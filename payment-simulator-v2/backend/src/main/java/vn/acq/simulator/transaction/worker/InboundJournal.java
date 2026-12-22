package vn.acq.simulator.transaction.worker;
import java.time.Instant;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.acq.simulator.journal.service.ExecutionJournalService;
@Service
public class InboundJournal {
    private final ExecutionJournalService journal;
    public InboundJournal(ExecutionJournalService journal) {this.journal=journal;}
    @Transactional public void invalid(String mti,Map<String,String> safe,Instant at,ExecutionJournalService.ParseFailure failure) {journal.message(null,"INBOUND",mti,safe,null,at,failure);}
}
