package vn.acq.simulator.card.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.util.Objects;
import vn.acq.simulator.user.entity.User;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.ArrayList;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;
import vn.acq.simulator.card.crypto.CardPayloadCipher;
import vn.acq.simulator.card.dto.*;
import vn.acq.simulator.card.entity.TestCard;
import vn.acq.simulator.card.mapper.TestCardMapper;
import vn.acq.simulator.card.repository.TestCardRepository;
import vn.acq.simulator.common.api.*;
import vn.acq.simulator.common.security.Actor;
import vn.acq.simulator.journal.service.AuditJournal;
import vn.acq.simulator.transaction.port.CardWireData;
import vn.acq.simulator.transaction.service.CardMutationPolicy;
import vn.acq.simulator.user.service.UserAccessService;

@Service
@Transactional
public class TestCardService {
    public record Deletion(UUID id,String deletionMode) {}
    private static final long PAN_LOCK=0x414351563250414eL;
    private final TestCardRepository cards;
    private final CardPayloadCipher cipher;
    private final CardMutationPolicy policy;
    private final UserAccessService access;
    private final AuditJournal audit;
    private final EntityManager em;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    public TestCardService(TestCardRepository cards,CardPayloadCipher cipher,CardMutationPolicy policy,UserAccessService access,
            AuditJournal audit,EntityManager em,JdbcTemplate jdbc,Clock clock) {
        this.cards=cards;this.cipher=cipher;this.policy=policy;this.access=access;this.audit=audit;this.em=em;this.jdbc=jdbc;this.clock=clock;
    }
    private void admin(Actor actor) { if(!access.requireActive(actor.id()).isAdmin()) throw new ApiException("ACCESS_DENIED"); }
    private TestCardResponse response(TestCard card) {
        User tester=card.getAssignedTesterId()==null?null:em.find(User.class,card.getAssignedTesterId());
        return TestCardMapper.response(card,tester==null?null:tester.getUsername());
    }
    public TestCardResponse assign(Actor actor,UUID id,UUID testerId) {
        admin(actor);
        if(testerId!=null) {
            User tester=em.find(User.class,testerId,LockModeType.PESSIMISTIC_WRITE);
            if(tester==null || !"TESTER".equals(tester.getRole()) || !"ACTIVE".equals(tester.getStatus()))
                throw new ApiException("ASSIGNED_TESTER_UNAVAILABLE");
        }
        TestCard card=cards.lockById(id).orElseThrow(()->new ApiException("TEST_CARD_NOT_FOUND"));
        if(Objects.equals(card.getAssignedTesterId(),testerId)) return response(card);
        card.setAssignedTesterId(testerId);card.setUpdatedAt(clock.instant());
        audit.catalogChange(actor,"TEST_CARD",id,"ASSIGNMENT_CHANGED",List.of("assignedTesterId"));
        return response(card);
    }
    private void panLock() { em.createNativeQuery("SELECT 1 FROM pg_advisory_xact_lock(:key)").setParameter("key",PAN_LOCK).getSingleResult(); }
    private void uniquePan(String pan,UUID excluded) {
        for(var existing:cards.findAll()) {
            if(existing.getId().equals(excluded)) continue;
            if(cipher.decrypt(existing.getId(),existing.getProtectedPayload()).pan().equals(pan)) throw new ApiException("TEST_CARD_ALREADY_EXISTS");
        }
    }
    @Transactional(readOnly=true)
    public TestCardResponse get(Actor actor,UUID id) {
        boolean admin=access.requireActive(actor.id()).isAdmin();
        return response(cards.findById(id).filter(c -> admin || c.isActive() && actor.id().equals(c.getAssignedTesterId())).orElseThrow(() -> new ApiException("TEST_CARD_NOT_FOUND")));
    }
    @Transactional(readOnly=true)
    public PageResponse<TestCardResponse> list(Actor actor,Boolean active,String keyword,int page,int size) {
        return list(actor,active,keyword,page,size,false);
    }
    @Transactional(readOnly=true)
    public PageResponse<TestCardResponse> list(Actor actor,Boolean active,String keyword,int page,int size,boolean forTransaction) {
        return list(actor,active,keyword,page,size,forTransaction,null);
    }
    @Transactional(readOnly=true)
    public PageResponse<TestCardResponse> list(Actor actor,Boolean active,String keyword,int page,int size,boolean forTransaction,String responsible) {
        boolean admin=access.requireActive(actor.id()).isAdmin();String pattern=InputRules.contains(keyword);
        boolean filterOwner=responsible!=null && !responsible.isBlank();
        UUID testerId;
        try {testerId=!filterOwner || "ADMIN".equals(responsible)?null:UUID.fromString(responsible);}
        catch(IllegalArgumentException invalid) {throw new ApiException("INVALID_REQUEST");}
        if(keyword!=null && keyword.trim().matches("[0-9]{5,}")) throw new ApiException("INVALID_REQUEST");
        var rows=cards.findAll((root,query,cb) -> cb.and(admin?cb.conjunction():cb.isTrue(root.get("active")),
            admin?(forTransaction?cb.isNull(root.get("assignedTesterId")):cb.conjunction()):cb.equal(root.get("assignedTesterId"),actor.id()),
            !filterOwner?cb.conjunction():testerId==null?cb.isNull(root.get("assignedTesterId")):cb.equal(root.get("assignedTesterId"),testerId),
            active==null?cb.conjunction():cb.equal(root.get("active"),active),
            cb.or(cb.like(cb.lower(root.get("name")),pattern,'\\'),cb.like(root.get("maskedPan"),pattern,'\\'))),InputRules.page(page,size,"createdAt"));
        return PageResponse.of(rows.map(this::response));
    }
    public TestCardResponse create(Actor actor,TestCardRequest input) {
        admin(actor);if(input.name()==null || input.active()!=null) throw new ApiException("INVALID_REQUEST");
        CardInputRules.validate(input,clock);panLock();uniquePan(input.pan(),null);
        TestCard card=new TestCard();card.setName(input.name());card.setCreatedBy(actor.id());
        card.setCreatedAt(clock.instant());card.setUpdatedAt(clock.instant());
        card.setMaskedPan(TestCardMapper.mask(input.pan()));card.setProtectedPayload(cipher.encrypt(card.getId(),wire(input)));
        // UUID được cấp trước mã hóa để AAD gắn với đúng khóa chính, không cần cột revision.
        em.persist(card);em.flush();audit.catalogChange(actor,"TEST_CARD",card.getId(),"CREATED",List.of("name","pan","expiryYymm","track2"));
        return response(card);
    }
    public TestCardResponse update(Actor actor,UUID id,TestCardRequest input) {
        admin(actor);if(input.hasPayload()) { CardInputRules.validate(input,clock);panLock(); }
        TestCard card=cards.lockById(id).orElseThrow(() -> new ApiException("TEST_CARD_NOT_FOUND"));
        var fields=new ArrayList<String>();
        if(input.hasPayload()) {
            if(!policy.canReplace(id).allowed()) throw new ApiException("TEST_CARD_DATA_IN_USE");
            uniquePan(input.pan(),id);card.setProtectedPayload(cipher.encrypt(id,wire(input)));card.setMaskedPan(TestCardMapper.mask(input.pan()));
            fields.addAll(List.of("pan","expiryYymm","track2"));
        }
        if(input.name()!=null) { card.setName(input.name());fields.add("name"); }
        if(input.active()!=null) { card.setActive(input.active());fields.add("active"); }
        if(fields.isEmpty()) throw new ApiException("INVALID_REQUEST");
        card.setUpdatedAt(clock.instant());audit.catalogChange(actor,"TEST_CARD",id,"UPDATED",fields);return response(card);
    }
    private CardWireData wire(TestCardRequest input) { return new CardWireData(input.pan(),input.expiryYymm(),input.track2()); }
    public RevealedCardResponse reveal(Actor actor,UUID id) {
        admin(actor);var card=cards.findById(id).orElseThrow(() -> new ApiException("TEST_CARD_NOT_FOUND"));
        var data=cipher.decrypt(id,card.getProtectedPayload());audit.catalogChange(actor,"TEST_CARD",id,"DATA_REVEALED",List.of());
        return new RevealedCardResponse(id,data.pan(),data.expiryYymm(),data.track2());
    }
    public Deletion delete(Actor actor,UUID id) {
        admin(actor);var card=cards.lockById(id).orElseThrow(() -> new ApiException("TEST_CARD_NOT_FOUND"));
        boolean used=Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM transactions WHERE test_card_id=? UNION ALL SELECT 1 FROM events WHERE details->>'cardId'=?)",Boolean.class,id,id.toString()));
        if(used) { card.setActive(false);card.setUpdatedAt(clock.instant()); } else { cards.delete(card);cards.flush(); }
        audit.catalogChange(actor,"TEST_CARD",id,"DELETED",List.of("active"));return new Deletion(id,used?"DEACTIVATED":"HARD");
    }
}
