package vn.acq.simulator.user.service;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import vn.acq.simulator.auth.service.PasswordPolicy;
import vn.acq.simulator.common.api.InputRules;
import vn.acq.simulator.common.security.Actor;
import vn.acq.simulator.user.entity.User;
import vn.acq.simulator.user.repository.UserRepository;
import vn.acq.simulator.user.dto.CreateTesterRequest;
import vn.acq.simulator.merchant.dto.MerchantRequest;
import vn.acq.simulator.merchant.service.MerchantService;
import vn.acq.simulator.terminal.dto.CreateTerminalRequest;
import vn.acq.simulator.terminal.service.TerminalService;
import vn.acq.simulator.card.dto.TestCardRequest;
import vn.acq.simulator.card.service.TestCardService;
import vn.acq.simulator.journal.entity.Event;
import vn.acq.simulator.journal.repository.EventRepository;

/** Opt-in bootstrap of an isolated v2 database. Never connects to the legacy database. */
@Service
public class DemoBootstrapService {
 public record Accounts(String adminUsername,String adminPassword,String testerUsername,String testerPassword) {
   @Override public String toString(){return "Accounts[redacted]";}
 }
 public record SeedTerminal(String terminalType,String name,String tid,String merchantMid,String operatorName,String acceptorId,String mcc,String location) {}
 public record Catalog(List<MerchantRequest> merchants,List<SeedTerminal> terminals,List<TestCardRequest> cards) {
   @Override public String toString(){return "Catalog[redacted]";}
 }
 private final UserRepository users;private final PasswordEncoder passwords;private final TesterService testers;
 private final MerchantService merchants;private final TerminalService terminals;private final TestCardService cards;
 private final JdbcTemplate jdbc;private final EventRepository events;
 public DemoBootstrapService(UserRepository users,PasswordEncoder passwords,TesterService testers,MerchantService merchants,TerminalService terminals,TestCardService cards,JdbcTemplate jdbc,EventRepository events){this.users=users;this.passwords=passwords;this.testers=testers;this.merchants=merchants;this.terminals=terminals;this.cards=cards;this.jdbc=jdbc;this.events=events;}
 @Transactional
 public void initialize(Accounts settings,Catalog catalog){
   InputRules.matches(settings.adminUsername(),"[A-Za-z0-9._-]{3,50}");InputRules.matches(settings.testerUsername(),"[A-Za-z0-9._-]{3,50}");
   PasswordPolicy.validate(settings.adminPassword());PasswordPolicy.validate(settings.testerPassword());
   if(settings.adminUsername().equals(settings.testerUsername()))throw new IllegalStateException("Distinct bootstrap usernames required");
   jdbc.execute("SELECT pg_advisory_xact_lock(82621401)");
   User admin=users.findByUsername(settings.adminUsername()).orElseGet(()->{User u=new User();u.setUsername(settings.adminUsername());u.setDisplayName(settings.adminUsername());u.setPasswordHash(passwords.encode(settings.adminPassword()));u.setRole("ADMIN");return users.saveAndFlush(u);});
   if(!"ADMIN".equals(admin.getRole()))throw new IllegalStateException("Bootstrap admin identity conflicts with existing account");
   Actor actor=new Actor(admin.getId(),"ADMIN");
   var existing=testersAccount(settings.testerUsername());
   if(existing==null)testers.create(actor,new CreateTesterRequest(settings.testerUsername(),settings.testerUsername(),settings.testerPassword()));
   else if(!"TESTER".equals(existing.getRole()))throw new IllegalStateException("Bootstrap tester identity conflicts with existing account");
   if(catalog==null || jdbc.queryForObject("select count(*) from events where event_type='DEMO_CATALOG_IMPORTED'",Long.class)>0)return;
   if(catalog.merchants()==null || catalog.terminals()==null || catalog.cards()==null)throw new IllegalStateException("Incomplete demo catalog");
   var merchantIds=new java.util.HashMap<String,UUID>();
   for(var input:catalog.merchants()){var saved=merchants.create(actor,input);merchantIds.put(saved.mid(),saved.id());}
   for(var input:catalog.terminals()){
     UUID merchantId=input.merchantMid()==null?null:merchantIds.get(input.merchantMid());
     terminals.create(actor,new CreateTerminalRequest(input.terminalType(),input.name(),input.tid(),merchantId,input.operatorName(),input.acceptorId(),input.mcc(),input.location()));
   }
   for(var input:catalog.cards())cards.create(actor,input);
   Event marker=new Event();marker.setActorId(admin.getId());marker.setEventType("DEMO_CATALOG_IMPORTED");marker.setDetails(Map.of("merchants",catalog.merchants().size(),"terminals",catalog.terminals().size(),"cards",catalog.cards().size()));events.save(marker);
 }
 private User testersAccount(String name){return users.findByUsername(name).orElse(null);}
}
