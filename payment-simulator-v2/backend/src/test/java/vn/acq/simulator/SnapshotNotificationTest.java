package vn.acq.simulator;

import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.socket.*;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
import vn.acq.simulator.auth.service.*;
import vn.acq.simulator.notification.*;

@Import({SessionTracker.class,AuthorizedSessionRegistry.class,UpdatePublisher.class,NotificationProjection.class,SnapshotNotificationTest.Json.class})
class SnapshotNotificationTest extends TransactionDatabaseTest {
    @TestConfiguration static class Json {@Bean com.fasterxml.jackson.databind.ObjectMapper mapper() {return new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();}}
    @Autowired SessionTracker sessions;
    @Autowired AuthorizedSessionRegistry registry;
    @Autowired UpdatePublisher publisher;
    @Autowired com.fasterxml.jackson.databind.ObjectMapper json;
    WebSocketSession register(vn.acq.simulator.common.security.Actor actor,BlockingQueue<String> sent) throws Exception {
        var http=new MockHttpSession();var p=new SessionPrincipal(actor.id(),actor.role(),1);
        http.setAttribute(SessionCookies.LAST_ACTIVITY,clock.instant());http.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,new SecurityContextImpl(UsernamePasswordAuthenticationToken.authenticated(p,null,List.of())));sessions.register(actor.id(),http);
        var socket=mock(WebSocketSession.class);when(socket.getId()).thenReturn(UUID.randomUUID().toString());when(socket.isOpen()).thenReturn(true);when(socket.getAttributes()).thenReturn(Map.of("principal",p,"httpSessionId",http.getId()));
        doAnswer(call->{if(call.getArgument(0) instanceof TextMessage m)sent.add(m.getPayload());return null;}).when(socket).sendMessage(any());registry.register(socket);return socket;
    }
    @Test void afterCommitSnapshotUsesItsOwnLatestEventIdAndRollbackNeverPushes() throws Exception {
        var sent=new LinkedBlockingQueue<String>();var socket=register(tester,sent);
        try {
            UUID id=create(retail());String first=sent.poll(5,TimeUnit.SECONDS);assertNotNull(first);
            String eventId=json.readTree(first).path("eventId").asText();assertEquals(queries.detail(tester,id,Locale.ENGLISH).lastEventId(),eventId);
            assertThrows(IllegalStateException.class,()->new TransactionTemplate(manager).executeWithoutResult(tx->{lifecycle.claim(id).orElseThrow();throw new IllegalStateException("rollback");}));
            assertNull(sent.poll(150,TimeUnit.MILLISECONDS));lifecycle.claim(id).orElseThrow();String next=sent.poll(5,TimeUnit.SECONDS);assertNotNull(next);
            assertEquals(queries.detail(tester,id,Locale.ENGLISH).lastEventId(),json.readTree(next).path("eventId").asText());
            publisher.transactionChanged(id,Long.parseLong(eventId));assertNull(sent.poll(150,TimeUnit.MILLISECONDS));
        } finally {registry.remove(socket.getId());}
    }
    @Test void wsDeliveryFailureCannotRollbackAcceptanceOrBlockAnotherClient() throws Exception {
        var bad=register(tester,new LinkedBlockingQueue<>());var sent=new LinkedBlockingQueue<String>();var good=register(tester,sent);
        try {
            doThrow(new java.io.IOException("synthetic socket failure")).when(bad).sendMessage(any());UUID id=create(retail());
            assertNotNull(sent.poll(5,TimeUnit.SECONDS));verify(bad,timeout(2000)).close(any(CloseStatus.class));assertEquals("ACCEPTED",queries.detail(tester,id,Locale.ENGLISH).deliveryStatus());assertEquals(1,count("submissions"));
        } finally {registry.remove(bad.getId());registry.remove(good.getId());}
    }
    @Test void sessionRevocationEventClosesEverySocketForThatUserOnly() throws Exception {
        var a=register(tester,new LinkedBlockingQueue<>());var b=register(tester,new LinkedBlockingQueue<>());var c=register(other,new LinkedBlockingQueue<>());
        try {sessions.invalidateUser(tester.id());verify(a).close(any(CloseStatus.class));verify(b).close(any(CloseStatus.class));verify(c,never()).close(any(CloseStatus.class));}
        finally {registry.remove(a.getId());registry.remove(b.getId());registry.remove(c.getId());}
    }
}
