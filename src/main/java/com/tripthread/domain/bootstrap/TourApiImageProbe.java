package com.tripthread.domain.bootstrap;

import com.tripthread.domain.bootstrap.config.PlaceSeedProperties;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import javax.imageio.ImageIO;

final class TourApiImageProbe {

    static boolean supportsHttps(String original, PlaceSeedProperties settings) throws InterruptedException {
        URI target = URI.create("https" + original.substring(4));
        try (var client = HttpClient.newBuilder().connectTimeout(settings.connectTimeout()).build()) {
            for (int redirects = 0; redirects <= 3; redirects++) {
                if (!allowed(target)) {
                    return false;
                }
                var request = HttpRequest.newBuilder(target).timeout(settings.requestTimeout()).build();
                var response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
                if (response.statusCode() == 200) {
                    return ImageIO.read(new ByteArrayInputStream(response.body())) != null;
                }
                var location = response.headers().firstValue("location");
                if (response.statusCode() / 100 != 3 || location.isEmpty()) {
                    return false;
                }
                target = target.resolve(location.get());
            }
        } catch (IOException | IllegalArgumentException ignored) {
            return false;
        }
        return false;
    }

    private static boolean allowed(URI target) {
        return "https".equals(target.getScheme()) && target.getHost() != null
                && target.getHost().endsWith(".visitkorea.or.kr") && target.getUserInfo() == null
                && (target.getPort() == -1 || target.getPort() == 443);
    }
}
