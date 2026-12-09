package com.arrowdatatech.adt_production_report.notification.websocket;

import org.springframework.stereotype.Component;
import org.springframework.web.socket.*;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.event.TransactionPhase;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Only an authenticated, employee-specific wake-up signal crosses this socket.
 * The durable notification payload is fetched by the authenticated REST endpoint. */
@Component
public class TaskNotificationSocket extends TextWebSocketHandler implements SubProtocolCapable {
    public record Assigned(UUID userId) { }
    private final ConcurrentHashMap<String, WebSocketSession> sessions = new ConcurrentHashMap<>();

    @Override public List<String> getSubProtocols() { return List.of("adt-notifications-v1"); }
    @Override public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        if (!valid(session)) { session.close(CloseStatus.POLICY_VIOLATION); return; }
        session.setTextMessageSizeLimit(128);
        sessions.put(session.getId(), new ConcurrentWebSocketSessionDecorator(session, 5000, 8192));
    }
    @Override protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        if (!valid(session)) { remove(session, CloseStatus.POLICY_VIOLATION); return; }
        if ("ping".equals(message.getPayload())) {
            WebSocketSession wrapped = sessions.get(session.getId());
            if (wrapped != null) send(wrapped, "pong");
        } else remove(session, CloseStatus.POLICY_VIOLATION);
    }
    @Override public void afterConnectionClosed(WebSocketSession session, CloseStatus status) { sessions.remove(session.getId()); }
    @Override public void handleTransportError(WebSocketSession session, Throwable error) { remove(session, CloseStatus.SERVER_ERROR); }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onAssigned(Assigned event) {
        sessions.values().forEach(session -> {
            if (event.userId().equals(session.getAttributes().get("userId"))) send(session, "task-assigned");
        });
    }
    private boolean valid(WebSocketSession session) {
        return session.isOpen() && session.getAttributes().get("userId") instanceof UUID
            && session.getAttributes().get("expiresAt") instanceof Long expires && expires > System.currentTimeMillis();
    }
    private void send(WebSocketSession session, String payload) {
        if (!valid(session)) { remove(session, CloseStatus.POLICY_VIOLATION); return; }
        try { session.sendMessage(new TextMessage(payload)); }
        catch (IOException | RuntimeException ex) { remove(session, CloseStatus.SERVER_ERROR); }
    }
    private void remove(WebSocketSession session, CloseStatus status) {
        WebSocketSession wrapped = sessions.remove(session.getId());
        try { (wrapped != null ? wrapped : session).close(status); } catch (IOException | RuntimeException ignored) { }
    }
}
