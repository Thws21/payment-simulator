package vn.acq.simulator.card.service;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.acq.simulator.card.crypto.CardPayloadCipher;
import vn.acq.simulator.card.dto.TestCardReference;
import vn.acq.simulator.card.repository.TestCardRepository;
import vn.acq.simulator.common.api.ApiException;
import vn.acq.simulator.common.security.Actor;
import vn.acq.simulator.card.entity.TestCard;
import vn.acq.simulator.transaction.port.*;

@Service
public class CardDataService implements CardDataSource {
    private final TestCardRepository cards;
    private final CardPayloadCipher cipher;
    public CardDataService(TestCardRepository cards,CardPayloadCipher cipher) { this.cards=cards;this.cipher=cipher; }
    @Override @Transactional(readOnly=true)
    public CardWireData forCard(UUID id) {
        var card=cards.findById(id).orElseThrow(() -> new ApiException("TEST_CARD_NOT_FOUND"));
        return cipher.decrypt(id,card.getProtectedPayload());
    }
    @Transactional
    public void lockForReversal(UUID id,Actor actor) {
        requireAssigned(cards.lockById(id).orElseThrow(()->new ApiException("TEST_CARD_NOT_FOUND")),actor);
    }
    private void requireAssigned(TestCard card,Actor actor) {
        boolean allowed=actor.isAdmin()?card.getAssignedTesterId()==null:actor.id().equals(card.getAssignedTesterId());
        if(!allowed) throw new ApiException("TEST_CARD_NOT_ASSIGNED");
    }
    @Transactional
    public TestCardReference requireActive(UUID id,Actor actor) {
        var card=cards.lockById(id).filter(c -> c.isActive()).orElseThrow(() -> new ApiException("TEST_CARD_UNAVAILABLE"));
        requireAssigned(card,actor);
        return new TestCardReference(id,card.getName(),card.getMaskedPan());
    }
}
