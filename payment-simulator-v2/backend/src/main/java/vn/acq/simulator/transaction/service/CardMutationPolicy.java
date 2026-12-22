package vn.acq.simulator.transaction.service;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CardMutationPolicy {
    private final JdbcTemplate jdbc;
    public CardMutationPolicy(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    @Transactional(propagation=Propagation.MANDATORY,readOnly=true)
    public CardEditDecision canReplace(UUID id) {
        boolean used=Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM transactions WHERE test_card_id=?)",Boolean.class,id));
        // Gate G2 chưa được xác minh: không đoán thời điểm hết nghĩa vụ reversal.
        return used?new CardEditDecision(false,"CARD_TRANSACTION_HISTORY_PRESENT"):new CardEditDecision(true,null);
    }
}
