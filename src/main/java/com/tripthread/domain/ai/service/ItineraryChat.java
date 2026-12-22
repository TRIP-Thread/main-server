package com.tripthread.domain.ai.service;

import java.io.IOException;
import okhttp3.MediaType;
import okhttp3.RequestBody;
import okio.BufferedSink;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Spring AI 2.0.2의 재시도 횟수는 요청이 아니라 HTTP 클라이언트 생성 시 결정된다. */
@Component
public class ItineraryChat {

    private final OpenAiChatModel chat;

    ItineraryChat(@Value("${spring.ai.openai.chat.base-url:${spring.ai.openai.base-url}}") String baseUrl,
                  @Value("${spring.ai.openai.chat.api-key:${spring.ai.openai.api-key}}") String key) {
        String endpoint = baseUrl.matches("https://api\\.openai\\.com/?") ? "https://api.openai.com/v1" : baseUrl;
        var options = OpenAiChatOptions.builder().baseUrl(endpoint).apiKey(key)
                .timeout(GenerationRun.TIMEOUT).maxRetries(0).build();
        chat = OpenAiChatModel.builder().options(options)
                .httpClientBuilderCustomizer(builder -> builder.interceptor(chain -> {
                    var request = chain.request();
                    return chain.proceed(request.newBuilder().post(new SingleUseBody(request.body())).build());
                })).build();
    }

    public ChatResponse call(Prompt prompt) {
        return chat.call(prompt);
    }

    // SDK 재시도와 별도로 OkHttp가 408 응답에 POST 본문을 다시 보내는 것을 막는다.
    private static final class SingleUseBody extends RequestBody {
        private final RequestBody body;

        SingleUseBody(RequestBody body) {
            this.body = body;
        }

        @Override
        public boolean isOneShot() {
            return true;
        }

        @Override
        public MediaType contentType() {
            return body.contentType();
        }

        @Override
        public long contentLength() throws IOException {
            return body.contentLength();
        }

        @Override
        public void writeTo(BufferedSink sink) throws IOException {
            body.writeTo(sink);
        }
    }
}
