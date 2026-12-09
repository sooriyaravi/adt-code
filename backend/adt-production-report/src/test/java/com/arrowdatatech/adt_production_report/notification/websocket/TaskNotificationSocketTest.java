package com.arrowdatatech.adt_production_report.notification.websocket;

import org.junit.jupiter.api.Test;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class TaskNotificationSocketTest {
    private WebSocketSession session(UUID user, long expiry) {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn(UUID.randomUUID().toString());
        when(session.isOpen()).thenReturn(true);
        Map<String,Object> attrs = new HashMap<>();
        if (user != null) attrs.put("userId", user);
        attrs.put("expiresAt", expiry);
        when(session.getAttributes()).thenReturn(attrs);
        return session;
    }

    @Test void onlyRecipientReceivesWakeUp() throws Exception {
        var socket = new TaskNotificationSocket();
        UUID recipient = UUID.randomUUID();
        var mine = session(recipient, Long.MAX_VALUE);
        var another = session(UUID.randomUUID(), Long.MAX_VALUE);
        socket.afterConnectionEstablished(mine);
        socket.afterConnectionEstablished(another);
        socket.onAssigned(new TaskNotificationSocket.Assigned(recipient));
        verify(mine).sendMessage(argThat(message -> "task-assigned".equals(message.getPayload())));
        verify(another, never()).sendMessage(any());
        assertEquals(java.util.List.of("adt-notifications-v1"), socket.getSubProtocols());
    }

    @Test void rejectsUnauthenticatedAndExpiredSessions() throws Exception {
        var socket = new TaskNotificationSocket();
        var noUser = session(null, Long.MAX_VALUE);
        var expired = session(UUID.randomUUID(), 0);
        socket.afterConnectionEstablished(noUser);
        socket.afterConnectionEstablished(expired);
        verify(noUser).close(CloseStatus.POLICY_VIOLATION);
        verify(expired).close(CloseStatus.POLICY_VIOLATION);
    }

    @Test void expirationStopsAnEstablishedSession() throws Exception {
        var socket = new TaskNotificationSocket();
        UUID user = UUID.randomUUID();
        var session = session(user, Long.MAX_VALUE);
        socket.afterConnectionEstablished(session);
        session.getAttributes().put("expiresAt", 0L);
        socket.handleTextMessage(session, new TextMessage("ping"));
        verify(session).close(any(CloseStatus.class));
        verify(session, never()).sendMessage(any());
    }
}
