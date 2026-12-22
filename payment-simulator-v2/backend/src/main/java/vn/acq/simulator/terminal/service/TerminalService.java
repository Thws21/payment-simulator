package vn.acq.simulator.terminal.service;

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
import vn.acq.simulator.merchant.service.MerchantService;
import vn.acq.simulator.merchant.entity.Merchant;
import vn.acq.simulator.merchant.dto.MerchantSnapshot;
import vn.acq.simulator.terminal.dto.*;
import vn.acq.simulator.terminal.entity.Terminal;
import vn.acq.simulator.terminal.mapper.TerminalMapper;
import vn.acq.simulator.terminal.repository.TerminalRepository;
import vn.acq.simulator.transaction.entity.Transaction;

@Service
@Transactional
public class TerminalService {
    public record Deletion(UUID id,String deletionMode) {}
    private final TerminalRepository terminals;
    private final MerchantService merchants;
    private final UserAccessService access;
    private final AuditJournal audit;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    public TerminalService(TerminalRepository terminals,MerchantService merchants,UserAccessService access,AuditJournal audit,JdbcTemplate jdbc,Clock clock) {
        this.terminals=terminals;this.merchants=merchants;this.access=access;this.audit=audit;this.jdbc=jdbc;this.clock=clock;
    }
    private void admin(Actor actor) { if(!access.requireActive(actor.id()).isAdmin()) throw new ApiException("ACCESS_DENIED"); }
    private MerchantSnapshot merchant(Terminal t) { return t.getMerchantId()==null?null:merchants.snapshotForTerminal(t.getMerchantId()); }
    @Transactional(readOnly=true)
    public TerminalResponse get(Actor actor,UUID id) {
        boolean admin=access.requireActive(actor.id()).isAdmin();
        var t=terminals.findById(id).orElseThrow(() -> new ApiException("TERMINAL_NOT_FOUND"));
        var response=TerminalMapper.response(t,merchant(t));
        if(!admin && !response.availableForNewTransactions()) throw new ApiException("TERMINAL_NOT_FOUND");return response;
    }
    @Transactional(readOnly=true)
    public PageResponse<TerminalResponse> list(Actor actor,TerminalFilter f) {
        boolean admin=access.requireActive(actor.id()).isAdmin();
        if(f.terminalType()!=null) InputRules.matches(f.terminalType(),"POS|ATM");
        String purpose=f.purpose()==null?"CATALOG":f.purpose();InputRules.matches(purpose,"CATALOG|HISTORY");
        if(f.transactionType()!=null && !List.of("RETAIL","CASH","BALANCE_INQUIRY","MINI_STATEMENT").contains(f.transactionType())) throw new ApiException("INVALID_REQUEST");
        String pattern=InputRules.contains(f.keyword());
        var rows=terminals.findAll((root,query,cb) -> {
            var conditions=new ArrayList<jakarta.persistence.criteria.Predicate>();
            if(f.terminalType()!=null) conditions.add(cb.equal(root.get("terminalType"),f.terminalType()));
            if(f.merchantId()!=null) conditions.add(cb.equal(root.get("merchantId"),f.merchantId()));
            if(f.active()!=null) conditions.add(cb.equal(root.get("active"),f.active()));
            conditions.add(cb.or(cb.like(cb.lower(root.get("name")),pattern,'\\'),cb.like(cb.lower(root.get("tid")),pattern,'\\')));
            if("HISTORY".equals(purpose)) {
                var history=query.subquery(UUID.class);var t=history.from(Transaction.class);history.select(t.get("id"));
                history.where(cb.and(cb.equal(t.get("terminalId"),root.get("id")),admin?cb.conjunction():cb.equal(t.get("requestedBy"),actor.id())));
                conditions.add(cb.exists(history));
            } else if(!admin) {
                conditions.add(cb.isTrue(root.get("active")));
                var availableMerchant=query.subquery(UUID.class);var m=availableMerchant.from(Merchant.class);availableMerchant.select(m.get("id"));
                availableMerchant.where(cb.equal(m.get("id"),root.get("merchantId")),cb.isTrue(m.get("active")));
                conditions.add(cb.or(cb.equal(root.get("terminalType"),"ATM"),cb.exists(availableMerchant)));
            }
            if("RETAIL".equals(f.transactionType())) conditions.add(cb.equal(root.get("terminalType"),"POS"));
            if("CASH".equals(f.transactionType()) || "MINI_STATEMENT".equals(f.transactionType())) conditions.add(cb.equal(root.get("terminalType"),"ATM"));
            return cb.and(conditions.toArray(jakarta.persistence.criteria.Predicate[]::new));
        },InputRules.page(f.page(),f.size(),"createdAt"));
        return PageResponse.of(rows.map(t -> TerminalMapper.response(t,merchant(t))));
    }
    public TerminalSnapshot requireForTransaction(UUID id,String type) {
        Terminal t=terminals.lockById(id).filter(Terminal::isActive).orElseThrow(() -> new ApiException("TERMINAL_UNAVAILABLE"));
        if(!TerminalMapper.supported(t.getTerminalType()).contains(type)) throw new ApiException("TRANSACTION_TYPE_NOT_SUPPORTED");
        MerchantSnapshot m;
        try { m=t.getMerchantId()==null?null:merchants.requireActiveForTerminal(t.getMerchantId()); }
        catch(ApiException error) { if("MERCHANT_UNAVAILABLE".equals(error.code())) throw new ApiException("TERMINAL_UNAVAILABLE");throw error; }
        return TerminalMapper.snapshot(t,m);
    }
    public TerminalResponse create(Actor actor,CreateTerminalRequest input) {
        admin(actor);if(input.merchantId()!=null) merchants.requireActiveForTerminal(input.merchantId());
        Terminal t=new Terminal();t.setName(input.name());t.setTerminalType(input.terminalType());t.setTid(input.tid());t.setMerchantId(input.merchantId());
        t.setOperatorName(input.operatorName());t.setAcceptorId(input.acceptorId());t.setMcc(input.mcc());t.setLocation(input.location());
        t.setCreatedAt(clock.instant());t.setUpdatedAt(clock.instant());save(t);
        audit.catalogChange(actor,"TERMINAL",t.getId(),"CREATED",List.of("name","tid","terminalType"));return TerminalMapper.response(t,merchant(t));
    }
    public TerminalResponse update(Actor actor,UUID id,UpdateTerminalRequest input) {
        admin(actor);Terminal t=terminals.lockById(id).orElseThrow(() -> new ApiException("TERMINAL_NOT_FOUND"));
        if(input.terminalType()!=null && !input.terminalType().equals(t.getTerminalType())) throw new ApiException("TERMINAL_TYPE_IMMUTABLE");
        if("POS".equals(t.getTerminalType()) && (input.operatorName()!=null || input.acceptorId()!=null || input.mcc()!=null)
            || "ATM".equals(t.getTerminalType()) && input.merchantId()!=null) throw new ApiException("INVALID_REQUEST");
        var fields=new ArrayList<String>();
        if(input.name()!=null) { t.setName(input.name());fields.add("name"); }
        if(input.tid()!=null) { t.setTid(input.tid());fields.add("tid"); }
        if(input.merchantId()!=null) { merchants.requireActiveForTerminal(input.merchantId());t.setMerchantId(input.merchantId());fields.add("merchantId"); }
        if(input.operatorName()!=null) { t.setOperatorName(input.operatorName());fields.add("operatorName"); }
        if(input.acceptorId()!=null) { t.setAcceptorId(input.acceptorId());fields.add("acceptorId"); }
        if(input.mcc()!=null) { t.setMcc(input.mcc());fields.add("mcc"); }
        if(input.location()!=null) { t.setLocation(input.location());fields.add("location"); }
        if(input.active()!=null) { t.setActive(input.active());fields.add("active"); }
        if(fields.isEmpty()) throw new ApiException("INVALID_REQUEST");
        t.setUpdatedAt(clock.instant());save(t);audit.catalogChange(actor,"TERMINAL",id,"UPDATED",fields);return TerminalMapper.response(t,merchant(t));
    }
    private void save(Terminal t) {
        try { terminals.saveAndFlush(t); }
        catch(DataIntegrityViolationException error) {
            if(UniqueConstraint.matches(error,"terminals_tid_key")) throw new ApiException("TID_ALREADY_EXISTS");throw error;
        }
    }
    public Deletion delete(Actor actor,UUID id) {
        admin(actor);Terminal t=terminals.lockById(id).orElseThrow(() -> new ApiException("TERMINAL_NOT_FOUND"));
        boolean used=Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM transactions WHERE terminal_id=? UNION ALL SELECT 1 FROM events WHERE details->>'terminalId'=?)",Boolean.class,id,id.toString()));
        if(used) { t.setActive(false);t.setUpdatedAt(clock.instant()); } else { terminals.delete(t);terminals.flush(); }
        audit.catalogChange(actor,"TERMINAL",id,"DELETED",List.of("active"));return new Deletion(id,used?"DEACTIVATED":"HARD");
    }
}
