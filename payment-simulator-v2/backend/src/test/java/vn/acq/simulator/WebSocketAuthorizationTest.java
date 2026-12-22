package vn.acq.simulator;

import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.socket.*;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
import vn.acq.simulator.auth.service.*;
import vn.acq.simulator.notification.*;
import vn.acq.simulator.common.security.Actor;

class WebSocketAuthorizationTest extends TransactionDatabaseTest {
    @org.springframework.beans.factory.annotation.Autowired vn.acq.simulator.user.service.UserAccessService users;
    final com.fasterxml.jackson.databind.ObjectMapper json=new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
    SessionTracker tracker() { return new SessionTracker(event-> { }); }
    MockHttpSession session(SessionTracker tracker,Actor actor) {
        var session=new MockHttpSession();var principal=new SessionPrincipal(actor.id(),actor.role(),1);
        session.setAttribute(SessionCookies.LAST_ACTIVITY,clock.instant());
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,new SecurityContextImpl(UsernamePasswordAuthenticationToken.authenticated(principal,null,List.of())));
        tracker.register(actor.id(),session);return session;
    }
    WebSocketSession socket(MockHttpSession http,Actor actor,BlockingQueue<String> sent) throws Exception {
        var socket=mock(WebSocketSession.class);when(socket.getId()).thenReturn(UUID.randomUUID().toString());when(socket.isOpen()).thenReturn(true);
        when(socket.getAttributes()).thenReturn(Map.of("httpSessionId",http.getId(),"principal",new SessionPrincipal(actor.id(),actor.role(),1)));
        doAnswer(call->{if(call.getArgument(0) instanceof TextMessage t)sent.add(t.getPayload());return null;}).when(socket).sendMessage(any());return socket;
    }
    @Test void testerOnlyOwnAdminAllAndPayloadContainsNoJournalOrProof() throws Exception {
        var tracker=tracker();
        try(var registry=new AuthorizedSessionRegistry(tracker,users,clock,json)) {
            var own=new LinkedBlockingQueue<String>();var foreign=new LinkedBlockingQueue<String>();var all=new LinkedBlockingQueue<String>();
            registry.register(socket(session(tracker,tester),tester,own));registry.register(socket(session(tracker,other),other,foreign));registry.register(socket(session(tracker,admin),admin,all));
            UUID id=create(retail());var publisher=new UpdatePublisher(registry,new NotificationProjection(queries));publisher.transactionChanged(id,1);
            String payload=own.poll(5,TimeUnit.SECONDS);assertNotNull(payload);String adminPayload=all.poll(5,TimeUnit.SECONDS);assertNotNull(adminPayload);assertTrue(json.readTree(adminPayload).at("/data/allowedActions/addReviewNote").asBoolean());assertNull(foreign.poll(150,TimeUnit.MILLISECONDS));
            assertTrue(payload.contains("TRANSACTION_UPDATED"));for(String forbidden:List.of("dispatchToken","panProof","fingerprint","messages","timeline","ciphertext",CardDatabaseTest.PAN))assertFalse(payload.contains(forbidden),forbidden);
            var state=json.readTree(payload);assertFalse(state.at("/data/allowedActions/addReviewNote").asBoolean());
            publisher.connectionChanged(new vn.acq.simulator.integration.napas.dto.NapasConnectionView("DISCONNECTED","localhost",19000,5000,"NAPAS_SIMULATOR_V1",null,null,null,clock.instant(),false,false,"TCP_DISCONNECTED",UUID.randomUUID(),"1"));
            assertNotNull(all.poll(5,TimeUnit.SECONDS));assertNull(own.poll(150,TimeUnit.MILLISECONDS));
        }
    }
    @Test void logoutClosesOnlyThatSessionResetClosesAllAndHeartbeatDoesNotExtendIdle() throws Exception {
        var tracker=tracker();
        try(var registry=new AuthorizedSessionRegistry(tracker,users,clock,json)) {
            var first=session(tracker,tester);var second=session(tracker,tester);var a=socket(first,tester,new LinkedBlockingQueue<>());var b=socket(second,tester,new LinkedBlockingQueue<>());
            registry.register(a);registry.register(b);registry.closeSession(first.getId());verify(a).close(any(CloseStatus.class));verify(b,never()).close(any(CloseStatus.class));
            Object before=second.getAttribute(SessionCookies.LAST_ACTIVITY);registry.heartbeat();assertEquals(before,second.getAttribute(SessionCookies.LAST_ACTIVITY));
            jdbc.update("UPDATE users SET auth_version=auth_version+1 WHERE id=?",tester.id());registry.sweep();verify(b,timeout(1000)).close(any(CloseStatus.class));
            var expired=session(tracker,other);var c=socket(expired,other,new LinkedBlockingQueue<>());registry.register(c);clock.value=START.plus(SessionCookies.IDLE);registry.sweep();verify(c).close(any(CloseStatus.class));
        }
    }
    @Test void revocationDuringProjectionPreventsSendWithoutInterruptingDatabaseWork() throws Exception {
        var tracker=tracker();var http=session(tracker,tester);var sent=new LinkedBlockingQueue<String>();var socket=socket(http,tester,sent);
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var finished=new CountDownLatch(1);var interrupted=new java.util.concurrent.atomic.AtomicBoolean();
        try(var registry=new AuthorizedSessionRegistry(tracker,users,clock,json)) {
            registry.register(socket);UUID id=create(retail());
            registry.transaction(id,actor->{entered.countDown();try {release.await(5,TimeUnit.SECONDS);}catch(InterruptedException error){interrupted.set(true);}finally{finished.countDown();}return vn.acq.simulator.notification.dto.TransactionUpdated.from(queries.detail(actor,id,Locale.ENGLISH));});
            assertTrue(entered.await(5,TimeUnit.SECONDS));registry.closeSession(http.getId());release.countDown();assertTrue(finished.await(5,TimeUnit.SECONDS));
            assertFalse(interrupted.get());assertNull(sent.poll(150,TimeUnit.MILLISECONDS));
        } finally {release.countDown();}
    }
}
