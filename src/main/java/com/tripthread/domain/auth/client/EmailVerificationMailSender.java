package com.tripthread.domain.auth.client;

import com.tripthread.domain.auth.enums.EmailVerificationPurpose;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
public class EmailVerificationMailSender {

    private final JavaMailSender mailSender;
    private final String from;

    public EmailVerificationMailSender(JavaMailSender mailSender, @Value("${app.mail.from}") String from) {
        this.mailSender = mailSender;
        this.from = from;
    }

    public void send(String recipient, EmailVerificationPurpose purpose, String code) {
        if (!StringUtils.hasText(from)) {
            throw new BusinessException(ErrorCode.AUTH_EMAIL_SEND_FAILED);
        }

        String action = switch (purpose) {
            case SIGNUP -> "회원가입";
            case PASSWORD_RESET -> "비밀번호 재설정";
        };
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(recipient);
        message.setSubject("[TRIP Thread] " + action + " 이메일 인증 코드");
        message.setText("인증 코드: " + code + "\n이 코드는 발급 후 5분 동안 유효합니다.");
        try {
            mailSender.send(message);
        } catch (MailException ex) {
            // SMTP 예외에는 메일 내용이 포함될 수 있으므로 응답과 로그에 전달하지 않는다.
            throw new BusinessException(ErrorCode.AUTH_EMAIL_SEND_FAILED);
        }
    }
}
