package com.tripthread.domain.chat.websocket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tripthread.domain.trip.dto.response.TripChatMembership;
import com.tripthread.domain.trip.service.TripChatService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.security.JwtTokenProvider;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageHandler;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;

class ChatChannelSecurityTest {
    private final JwtTokenProvider tokens = mock(JwtTokenProvider.class);
    private final TripChatService memberships = mock(TripChatService.class);
    private final ChatSessionRegistry sessions = mock(ChatSessionRegistry.class);
    private final ChatConnectionValidator validator = new ChatConnectionValidator(tokens, memberships, sessions);
    private final MessageChannel channel = mock(MessageChannel.class);
    private final TripChatMembership member = new TripChatMembership(7L, LocalDateTime.now(), 10L, null);
    private final ChatConnection connection = new ChatConnection(33L, 7L, "token", member);

    @BeforeEach
    void setUp() {
        when(sessions.find("session")).thenReturn(connection);
    }

    @Test
    void rejectsExpiredTokenOnEverySubsequentFrame() {
        when(tokens.parseAccessToken("token")).thenThrow(new BusinessException(ErrorCode.AUTH_TOKEN_EXPIRED));
        assertThatThrownBy(() -> validator.requireValid("session"))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.AUTH_TOKEN_EXPIRED));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/topic/trips/33/messages", "/app/trips/34/messages", "/queue/errors", "/app/unknown"})
    void rejectsDirectBrokerSendAndCrossRoomSend(String destination) {
        validMember();
        var inbound = new ChatInboundInterceptor(tokens, memberships, sessions, validator);
        var headers = StompHeaderAccessor.create(StompCommand.SEND);
        headers.setSessionId("session");
        headers.setDestination(destination);
        Message<byte[]> message = MessageBuilder.createMessage(new byte[0], headers.getMessageHeaders());
        assertThatThrownBy(() -> inbound.preSend(message, channel)).isInstanceOf(BusinessException.class);
    }

    @Test
    void deniesQueuedDeliveryIfTokenExpiredBeforeTransportHandlesIt() {
        when(tokens.parseAccessToken("token")).thenThrow(new BusinessException(ErrorCode.AUTH_TOKEN_EXPIRED));
        var outbound = new ChatOutboundInterceptor(validator, sessions);
        assertThat(outbound.beforeHandle(outboundMessage(11L), channel, mock(MessageHandler.class))).isNull();
        verify(sessions).reject("session", ErrorCode.AUTH_TOKEN_EXPIRED);
    }

    @Test
    void deniesDeliveryAtOrBeforeBoundaryButAllowsANewMessage() {
        validMember();
        var outbound = new ChatOutboundInterceptor(validator, sessions);
        assertThat(outbound.beforeHandle(outboundMessage(10L), channel, mock(MessageHandler.class))).isNull();
        assertThat(outbound.beforeHandle(outboundMessage(11L), channel, mock(MessageHandler.class))).isNotNull();
    }

    @Test
    void rejectsOldSessionAfterRejoinEvenWhenItIsAnActiveMemberAgain() {
        when(tokens.parseAccessToken(any())).thenReturn(
                new com.tripthread.global.security.AuthPrincipal(7L, "test@example.test",
                        com.tripthread.domain.user.enums.UserRole.USER));
        when(memberships.getMembership(33L, 7L))
                .thenReturn(new TripChatMembership(7L, member.joinedAt().plusSeconds(1), 10L, null));
        assertThatThrownBy(() -> validator.requireValid("session")).isInstanceOf(BusinessException.class);
    }

    private void validMember() {
        when(tokens.parseAccessToken("token")).thenReturn(
                new com.tripthread.global.security.AuthPrincipal(7L, "test@example.test",
                        com.tripthread.domain.user.enums.UserRole.USER));
        when(memberships.getMembership(33L, 7L)).thenReturn(member);
    }

    private Message<byte[]> outboundMessage(long messageId) {
        var headers = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
        headers.setSessionId("session");
        headers.setDestination("/topic/trips/33/messages");
        headers.setHeader(ChatOutboundInterceptor.MESSAGE_ID, messageId);
        return MessageBuilder.createMessage(new byte[0], headers.getMessageHeaders());
    }
}
