package vn.acq.simulator.merchant.service;

import java.util.List;
import java.util.ArrayList;
import java.util.UUID;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DataIntegrityViolationException;
import vn.acq.simulator.common.api.*;
import vn.acq.simulator.common.persistence.UniqueConstraint;
import vn.acq.simulator.common.security.Actor;
import vn.acq.simulator.user.service.UserAccessService;
import vn.acq.simulator.journal.service.AuditJournal;
import vn.acq.simulator.merchant.dto.*;
import vn.acq.simulator.merchant.entity.Merchant;
import vn.acq.simulator.merchant.mapper.MerchantMapper;
import vn.acq.simulator.merchant.repository.MerchantRepository;

@Service
@Transactional
public class MerchantService {
    public record Deletion(UUID id,String deletionMode) {}
    private final MerchantRepository merchants;
    private final UserAccessService access;
    private final AuditJournal audit;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    public MerchantService(MerchantRepository merchants,UserAccessService access,AuditJournal audit,JdbcTemplate jdbc,Clock clock) {
        this.merchants=merchants;this.access=access;this.audit=audit;this.jdbc=jdbc;this.clock=clock;
    }
    private void admin(Actor actor) { if(!access.requireActive(actor.id()).isAdmin()) throw new ApiException("ACCESS_DENIED"); }
    @Transactional(readOnly=true)
    public PageResponse<MerchantResponse> list(Actor actor,String keyword,Boolean active,int page,int size) {
        boolean admin=access.requireActive(actor.id()).isAdmin();String pattern=InputRules.contains(keyword);
        var rows=merchants.findAll((root,query,cb) -> cb.and(
            admin?cb.conjunction():cb.isTrue(root.get("active")),
            active==null?cb.conjunction():cb.equal(root.get("active"),active),
            cb.or(cb.like(cb.lower(root.get("name")),pattern,'\\'),cb.like(cb.lower(root.get("mid")),pattern,'\\'))),InputRules.page(page,size,"createdAt"));
        return PageResponse.of(rows.map(MerchantMapper::response));
    }
    @Transactional(readOnly=true)
    public MerchantResponse get(Actor actor,UUID id) {
        boolean admin=access.requireActive(actor.id()).isAdmin();
        return MerchantMapper.response(merchants.findById(id).filter(m -> admin || m.isActive()).orElseThrow(() -> new ApiException("MERCHANT_NOT_FOUND")));
    }
    @Transactional(readOnly=true)
    public MerchantSnapshot snapshotForTerminal(UUID id) {
        return MerchantMapper.snapshot(merchants.findById(id).orElseThrow(() -> new ApiException("MERCHANT_NOT_FOUND")));
    }
    public MerchantSnapshot requireActiveForTerminal(UUID id) {
        return MerchantMapper.snapshot(merchants.lockById(id).filter(Merchant::isActive).orElseThrow(() -> new ApiException("MERCHANT_UNAVAILABLE")));
    }
    public MerchantResponse create(Actor actor,MerchantRequest input) {
        admin(actor);
        if(input.mid()==null || input.name()==null || input.mcc()==null || input.location()==null || input.active()!=null) throw new ApiException("INVALID_REQUEST");
        Merchant m=new Merchant();m.setMid(input.mid());m.setName(input.name());m.setMcc(input.mcc());m.setLocation(input.location());
        m.setCreatedAt(clock.instant());m.setUpdatedAt(clock.instant());save(m);
        audit.catalogChange(actor,"MERCHANT",m.getId(),"CREATED",List.of("mid","name","mcc","location"));return MerchantMapper.response(m);
    }
    public MerchantResponse update(Actor actor,UUID id,MerchantRequest input) {
        admin(actor);Merchant m=merchants.lockById(id).orElseThrow(() -> new ApiException("MERCHANT_NOT_FOUND"));
        var fields=new ArrayList<String>();
        if(input.mid()!=null) { m.setMid(input.mid());fields.add("mid"); }
        if(input.name()!=null) { m.setName(input.name());fields.add("name"); }
        if(input.mcc()!=null) { m.setMcc(input.mcc());fields.add("mcc"); }
        if(input.location()!=null) { m.setLocation(input.location());fields.add("location"); }
        if(input.active()!=null) { m.setActive(input.active());fields.add("active"); }
        if(fields.isEmpty()) throw new ApiException("INVALID_REQUEST");
        m.setUpdatedAt(clock.instant());save(m);audit.catalogChange(actor,"MERCHANT",id,"UPDATED",fields);return MerchantMapper.response(m);
    }
    private void save(Merchant m) {
        try { merchants.saveAndFlush(m); }
        catch(DataIntegrityViolationException error) {
            if(UniqueConstraint.matches(error,"merchants_mid_key") || UniqueConstraint.matches(error,"merchants_wire_mid_key")) throw new ApiException("MID_ALREADY_EXISTS");throw error;
        }
    }
    public Deletion delete(Actor actor,UUID id) {
        admin(actor);Merchant m=merchants.lockById(id).orElseThrow(() -> new ApiException("MERCHANT_NOT_FOUND"));
        boolean used=Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM terminals WHERE merchant_id=? UNION ALL SELECT 1 FROM events WHERE details->>'merchantId'=?)",Boolean.class,id,id.toString()));
        if(used) { m.setActive(false);m.setUpdatedAt(clock.instant()); }
        else { merchants.delete(m);merchants.flush(); }
        audit.catalogChange(actor,"MERCHANT",id,"DELETED",List.of("active"));return new Deletion(id,used?"DEACTIVATED":"HARD");
    }
}
