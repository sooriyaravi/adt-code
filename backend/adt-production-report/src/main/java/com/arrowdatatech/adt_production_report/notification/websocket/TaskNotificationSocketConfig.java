package com.arrowdatatech.adt_production_report.notification.websocket;

import com.arrowdatatech.adt_production_report.config.CorsConfig;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.config.annotation.*;
import org.springframework.web.socket.server.HandshakeInterceptor;
import java.util.Map;
import java.util.UUID;

@Configuration
@EnableWebSocket
public class TaskNotificationSocketConfig implements WebSocketConfigurer {
    private final TaskNotificationSocket socket;
    public TaskNotificationSocketConfig(TaskNotificationSocket socket) { this.socket = socket; }

    @Override public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(socket, "/api/notifications/socket")
            .setAllowedOriginPatterns(CorsConfig.ALLOWED_ORIGIN_PATTERNS.toArray(String[]::new))
            .addInterceptors(new HandshakeInterceptor() {
                @Override public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                        WebSocketHandler handler, Map<String,Object> attributes) {
                    // JwtAuthFilter + the authenticated /api/notifications/** security rule run first.
                    if (!(request instanceof ServletServerHttpRequest servlet) || request.getPrincipal() == null) {
                        response.setStatusCode(HttpStatus.UNAUTHORIZED); return false;
                    }
                    Object expiry = servlet.getServletRequest().getAttribute("adt.notification.tokenExpiresAt");
                    if (!(expiry instanceof Long expires) || expires <= System.currentTimeMillis()) {
                        response.setStatusCode(HttpStatus.UNAUTHORIZED); return false;
                    }
                    try { attributes.put("userId", UUID.fromString(request.getPrincipal().getName())); }
                    catch (IllegalArgumentException ex) { response.setStatusCode(HttpStatus.UNAUTHORIZED); return false; }
                    attributes.put("expiresAt", expires);
                    return true;
                }
                @Override public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                        WebSocketHandler handler, Exception exception) { }
            });
    }
}
