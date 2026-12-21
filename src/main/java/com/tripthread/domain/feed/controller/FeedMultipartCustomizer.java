package com.tripthread.domain.feed.controller;

import com.tripthread.domain.feed.dto.request.CreatePostRequest;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.Encoding;
import io.swagger.v3.oas.models.media.Schema;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

@Component
class FeedMultipartCustomizer implements OpenApiCustomizer {

    @Override
    public void customise(OpenAPI api) {
        var posts = api.getPaths().get("/api/v1/posts");
        if (posts == null || posts.getPost() == null) {
            return;
        }
        // 누락 시 FEED 전용 오류를 반환하도록 선택 바인딩한 필드를 문서에는 필수로 표시한다.
        var body = posts.getPost().getRequestBody();
        body.setRequired(true);
        var form = body.getContent().get(MediaType.MULTIPART_FORM_DATA_VALUE);
        Schema<?> schema = form.getSchema();
        schema.setRequired(List.of("request", "images"));
        form.addEncoding("request", new Encoding().contentType(MediaType.APPLICATION_JSON_VALUE));
        Schema<?> images = schema.getProperties().get("images");
        images.setMinItems(1);
        images.setMaxItems(5);
        Schema<?> request = api.getComponents().getSchemas().get(CreatePostRequest.class.getSimpleName());
        request.setRequired(List.of("content", "placeMode", "placeIds"));
    }
}
