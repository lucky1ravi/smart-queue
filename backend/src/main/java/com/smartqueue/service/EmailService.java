package com.smartqueue.service;
import org.slf4j.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import java.util.concurrent.CompletableFuture;

/** Optional e-mail channel. Disabled by default (app.mail.enabled=false) - then it only logs. */
@Service
public class EmailService {
    private static final Logger log = LoggerFactory.getLogger(EmailService.class);
    private final ObjectProvider<JavaMailSender> sender;
    private final boolean enabled;
    private final String from;

    public EmailService(ObjectProvider<JavaMailSender> sender, @Value("${app.mail.enabled:false}") boolean enabled,
                        @Value("${app.mail.from:no-reply@smartqueue.local}") String from) {
        this.sender = sender; this.enabled = enabled; this.from = from;
    }

    public void send(String to, String subject, String body) {
        JavaMailSender s = sender.getIfAvailable();
        if (!enabled || s == null) { log.debug("[email disabled] to={} subject={}", to, subject); return; }
        CompletableFuture.runAsync(() -> {
            try {
                SimpleMailMessage m = new SimpleMailMessage();
                m.setFrom(from); m.setTo(to); m.setSubject(subject); m.setText(body);
                s.send(m);
            } catch (Exception e) { log.warn("Email to {} failed: {}", to, e.getMessage()); }
        });
    }
}
