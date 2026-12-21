package com.smartqueue.config;
import com.smartqueue.security.*;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.config.*;
import org.springframework.messaging.simp.stomp.*;
import org.springframework.messaging.support.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.web.socket.config.annotation.*;

/**
 * STOMP over WebSocket.
 *   /topic/org/{orgId}/queue   - public queue-change events (clients re-fetch)
 *   /user/queue/notifications  - private per-user notifications (JWT sent in CONNECT header)
 */
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {
    private final JwtService jwt;
    public WebSocketConfig(JwtService jwt) { this.jwt = jwt; }

    @Override public void configureMessageBroker(MessageBrokerRegistry r) {
        r.enableSimpleBroker("/topic", "/queue");
        r.setApplicationDestinationPrefixes("/app");
        r.setUserDestinationPrefix("/user");
    }

    @Override public void registerStompEndpoints(StompEndpointRegistry r) {
        r.addEndpoint("/ws").setAllowedOriginPatterns("*");
    }

    @Override public void configureClientInboundChannel(ChannelRegistration reg) {
        reg.interceptors(new ChannelInterceptor() {
            @Override public Message<?> preSend(Message<?> msg, MessageChannel ch) {
                StompHeaderAccessor acc = MessageHeaderAccessor.getAccessor(msg, StompHeaderAccessor.class);
                if (acc != null && StompCommand.CONNECT.equals(acc.getCommand())) {
                    String h = acc.getFirstNativeHeader("Authorization");
                    if (h != null && h.startsWith("Bearer ")) {
                        AuthUser u = jwt.parse(h.substring(7));
                        if (u != null) acc.setUser(new UsernamePasswordAuthenticationToken(u, null) {
                            @Override public String getName() { return u.getName(); }
                        });
                    }
                }
                return msg;
            }
        });
    }
}
