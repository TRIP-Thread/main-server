package com.tripthread.domain.auth.service;

import com.tripthread.domain.auth.enums.EmailVerificationPurpose;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.security.JwtProperties;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import javax.crypto.SecretKey;
import org.springframework.stereotype.Component;

@Component
public class EmailVerificationToken {

    private static final String TOKEN_TYPE = "email-verification";
    private static final String PURPOSE_CLAIM = "purpose";

    private final SecretKey key;
    private final JwtParser parser;

    public EmailVerificationToken(JwtProperties properties) {
        key = Keys.hmacShaKeyFor(properties.secret().getBytes(StandardCharsets.UTF_8));
        parser = Jwts.parser().verifyWith(key).require("type", TOKEN_TYPE).build();
    }

    public String issue(long verificationId, EmailVerificationPurpose purpose) {
        return Jwts.builder()
                .subject(Long.toString(verificationId))
                .claim("type", TOKEN_TYPE)
                .claim(PURPOSE_CLAIM, purpose.name())
                .signWith(key)
                .compact();
    }

    public long requireVerificationId(String token, EmailVerificationPurpose purpose) {
        try {
            var claims = parser.parseSignedClaims(token).getPayload();
            if (purpose.name().equals(claims.get(PURPOSE_CLAIM, String.class))) {
                return Long.parseLong(claims.getSubject());
            }
        } catch (JwtException | IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.AUTH_EMAIL_NOT_VERIFIED);
        }
        throw new BusinessException(ErrorCode.AUTH_EMAIL_NOT_VERIFIED);
    }
}
