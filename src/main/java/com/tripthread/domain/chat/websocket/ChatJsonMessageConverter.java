package com.tripthread.domain.chat.websocket;

import org.springframework.http.MediaType;
import org.springframework.messaging.converter.ByteArrayMessageConverter;

/** JSON is encoded once with the application's Jackson mapper, without Base64 conversion of byte arrays. */
final class ChatJsonMessageConverter extends ByteArrayMessageConverter {
    ChatJsonMessageConverter() {
        addSupportedMimeTypes(MediaType.APPLICATION_JSON);
    }
}
