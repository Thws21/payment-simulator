package vn.acq.simulator.notification;

import com.fasterxml.jackson.databind.*;
import jakarta.annotation.PreDestroy;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.*;
import vn.acq.simulator.auth.service.*;
import vn.acq.simulator.common.api.ApiException;
import vn.acq.simulator.common.security.Actor;
import vn.acq.simulator.notification.dto.*;
import vn.acq.simulator.integration.napas.dto.NapasConnectionView;
import vn.acq.simulator.user.service.UserAccessService;

@Component
public final class AuthorizedSessionRegistry implements AutoCloseable {
    private static final CloseStatus INVALID=new CloseStatus(1008,"Session no longer valid");
    private final ConcurrentHashMap<String,Client> clients=new ConcurrentHashMap<>();
    private final SessionTracker sessions;private final UserAccessService users;private final Clock clock;private final ObjectMapper json;
    private final AtomicBoolean closed=new AtomicBoolean();
    private static final class Client {
        final WebSocketSession socket;final String sessionId;final SessionPrincipal principal;final SnapshotCursor cursor=new SnapshotCursor();final AtomicBoolean closed=new AtomicBoolean();
        final ThreadPoolExecutor queue=new ThreadPoolExecutor(1,1,30,TimeUnit.SECONDS,new ArrayBlockingQueue<>(32),Thread.ofVirtual().name("acq-v2-ws-",0).factory(),new ThreadPoolExecutor.AbortPolicy());
        Client(WebSocketSession socket,String sessionId,SessionPrincipal principal) {this.socket=socket;this.sessionId=sessionId;this.principal=principal;queue.allowCoreThreadTimeOut(true);}
    }
    public AuthorizedSessionRegistry(SessionTracker sessions,UserAccessService users,Clock clock,ObjectMapper json) {this.sessions=sessions;this.users=users;this.clock=clock;this.json=json.copy().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);}
    public boolean authorized(String sessionId,SessionPrincipal principal) {
        try {return sessions.isLive(sessionId,principal,clock.instant()) && users.matchesActive(principal.userId(),principal.authVersion(),principal.role());}
        catch(RuntimeException unavailable) {return false;}
    }
    private boolean valid(Client client) {return !client.closed.get() && client.socket.isOpen() && authorized(client.sessionId,client.principal);}
    public void register(WebSocketSession socket) {
        Object id=socket.getAttributes().get("httpSessionId"),p=socket.getAttributes().get("principal");
        if(!(id instanceof String sessionId) || !(p instanceof SessionPrincipal principal) || !authorized(sessionId,principal) || closed.get()) {try {socket.close(INVALID);}catch(Exception ignored) {}return;}
        Client client=new Client(socket,sessionId,principal);Client old=clients.putIfAbsent(socket.getId(),client);
        if(old!=null)return;
        if(closed.get() || !valid(client))close(client,INVALID);
    }
    public void remove(String socketId) {Client client=clients.get(socketId);if(client!=null)close(client,CloseStatus.NORMAL);}
    @EventListener public void revoked(SessionTracker.SessionRevoked event) {closeSession(event.sessionId());}
    public void closeSession(String sessionId) {clients.values().stream().filter(c->c.sessionId.equals(sessionId)).toList().forEach(c->close(c,INVALID));}
    public void closeUser(UUID userId) {clients.values().stream().filter(c->c.principal.userId().equals(userId)).toList().forEach(c->close(c,INVALID));}
    private void close(Client client,CloseStatus status) {
        if(!client.closed.compareAndSet(false,true))return;clients.remove(client.socket.getId(),client);client.queue.getQueue().clear();client.queue.shutdown();
        try {client.socket.close(status);}catch(Exception ignored) { /* delivery never alters financial state */ }
    }
    private void enqueue(Client client,Runnable task) {
        if(client.closed.get())return;
        try {client.queue.execute(()-> {try {if(!valid(client)) {close(client,INVALID);return;}task.run();}catch(Exception failed) {close(client,CloseStatus.SERVER_ERROR);}});}
        catch(RejectedExecutionException overloaded) {close(client,new CloseStatus(1013,"Synchronize again"));}
    }
    private void send(Client client,Object data) throws Exception {if(!valid(client)) {close(client,INVALID);return;}client.socket.sendMessage(new TextMessage(json.writeValueAsString(data)));}
    public void transaction(UUID id,Function<Actor,TransactionUpdated> projection) {
        for(Client client:clients.values())enqueue(client,()-> {
            TransactionUpdated update;
            try {update=projection.apply(new Actor(client.principal.userId(),client.principal.role()));}
            catch(ApiException inaccessible) {return;}
            if(!client.cursor.transaction(id,update.eventId()))return;
            try {send(client,update);}catch(Exception failed) {close(client,CloseStatus.SERVER_ERROR);}
        });
    }
    public void connection(NapasConnectionView data) {
        for(Client client:clients.values())if("ADMIN".equals(client.principal.role()))enqueue(client,()-> {
            if(!client.cursor.connection(data.runtimeId().toString(),data.connectionSequence()))return;
            try {send(client,new NapasConnectionUpdated(data));}catch(Exception failed) {close(client,CloseStatus.SERVER_ERROR);}
        });
    }
    public void sweep() {for(Client client:clients.values())if(!valid(client))close(client,INVALID);}
    public void check(String socketId) {var client=clients.get(socketId);if(client!=null && !valid(client))close(client,INVALID);}
    public void heartbeat() {for(Client client:clients.values())enqueue(client,()-> {try {if(valid(client))client.socket.sendMessage(new PingMessage());else close(client,INVALID);}catch(Exception failed) {close(client,CloseStatus.SERVER_ERROR);}});}
    @Override @PreDestroy public void close() {closed.set(true);for(Client client:clients.values())close(client,CloseStatus.GOING_AWAY);}
}
