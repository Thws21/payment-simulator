package vn.acq.simulator.notification;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.*;
import org.springframework.web.socket.handler.AbstractWebSocketHandler;
import org.springframework.web.socket.adapter.standard.StandardWebSocketSession;
@Component
public final class TransactionSocketHandler extends AbstractWebSocketHandler {
    private final AuthorizedSessionRegistry sessions;
    public TransactionSocketHandler(AuthorizedSessionRegistry sessions) {this.sessions=sessions;}
    @Override public void afterConnectionEstablished(WebSocketSession session) {
        session.setTextMessageSizeLimit(1024);session.setBinaryMessageSizeLimit(1024);
        // Spring Boot embedded Tomcat: bound blocking basicRemote.send so slow peers cannot pin a sender indefinitely.
        if(session instanceof StandardWebSocketSession standard)standard.getNativeSession().getUserProperties().put("org.apache.tomcat.websocket.BLOCKING_SEND_TIMEOUT",5000L);
        sessions.register(session);
    }
    @Override protected void handleTextMessage(WebSocketSession session,TextMessage message) throws Exception {session.close(new CloseStatus(1008,"Use HTTP for commands"));sessions.remove(session.getId());}
    @Override protected void handleBinaryMessage(WebSocketSession session,BinaryMessage message) throws Exception {session.close(CloseStatus.NOT_ACCEPTABLE);sessions.remove(session.getId());}
    @Override protected void handlePongMessage(WebSocketSession session,PongMessage message) {sessions.check(session.getId());}
    @Override public void afterConnectionClosed(WebSocketSession session,CloseStatus status) {sessions.remove(session.getId());}
    @Override public void handleTransportError(WebSocketSession session,Throwable exception) {sessions.remove(session.getId());}
}
