package com.soa.spiriponzi.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.MissingNode;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.HttpURLConnection;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Timed-visit ads sold by EarnWall and Offerwall.GG. The provider runs the visit and its timer;
 * points are only credited by the signed postback handled by {@link OfferwallService}.
 */
@Service
@Slf4j
public class PartnerAdService {

    private static final String EARNWALL_URL = "https://earnwall.net/api/ppc";
    private static final String OFFERWALL_URL = "https://offerwall.gg/api/v1/traffic";
    private static final int LIMIT = 20;

    public record PartnerAd(
            String title, String description, String imageUrl, int durationSeconds, int points, String url) {}

    private final RestTemplate client;
    private final String earnwallPlacementKey;
    private final String earnwallSecretKey;
    private final String offerwallPublicKey;
    private final String offerwallSecretKey;
    private final boolean offerwallRequireSignature;

    @Autowired
    public PartnerAdService(
            RestTemplateBuilder builder,
            @Value("${earnwall.placement-key:}") String earnwallPlacementKey,
            @Value("${earnwall.secret-key:}") String earnwallSecretKey,
            @Value("${offerwall.public-key:}") String offerwallPublicKey,
            @Value("${offerwall.secret-key:}") String offerwallSecretKey,
            @Value("${offerwall.require-signature:false}") boolean offerwallRequireSignature) {
        this(builder.requestFactory(NoRedirectRequestFactory::new)
                        .setConnectTimeout(Duration.ofSeconds(3))
                        .setReadTimeout(Duration.ofSeconds(15))
                        .build(),
                earnwallPlacementKey, earnwallSecretKey,
                offerwallPublicKey, offerwallSecretKey, offerwallRequireSignature);
    }

    PartnerAdService(
            RestTemplate client,
            String earnwallPlacementKey,
            String earnwallSecretKey,
            String offerwallPublicKey,
            String offerwallSecretKey,
            boolean offerwallRequireSignature) {
        this.client = client;
        this.earnwallPlacementKey = earnwallPlacementKey;
        this.earnwallSecretKey = earnwallSecretKey;
        this.offerwallPublicKey = offerwallPublicKey;
        this.offerwallSecretKey = offerwallSecretKey;
        this.offerwallRequireSignature = offerwallRequireSignature;
    }

    public List<PartnerAd> findEarnwallAds(long userId, String ip, String userAgent) {
        if (earnwallPlacementKey.isBlank() || earnwallSecretKey.isBlank()) {
            return List.of();
        }
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-EarnWall-Placement-Key", earnwallPlacementKey);
        headers.set("X-EarnWall-Secret-Key", earnwallSecretKey);
        Map<String, Object> body = Map.of(
                "user_id", Long.toString(userId),
                "ip", ip,
                "user_agent", userAgent,
                "limit", LIMIT);

        JsonNode response = call("EarnWall", URI.create(EARNWALL_URL), HttpMethod.POST,
                new HttpEntity<>(body, headers));

        List<PartnerAd> ads = new ArrayList<>();
        for (JsonNode item : response.path("campaigns")) {
            addIfValid(ads, "earnwall.net",
                    item.path("title"), item.path("description"), item.path("image_url"),
                    item.path("duration_seconds"), item.path("reward"), item.path("visit_url"));
        }
        return ads;
    }

    public List<PartnerAd> findOfferwallAds(long userId, String ip, String userAgent) {
        // Without signed callbacks a completed visit would never be credited.
        if (offerwallPublicKey.isBlank() || offerwallSecretKey.isBlank() || !offerwallRequireSignature) {
            return List.of();
        }
        URI uri = UriComponentsBuilder.fromUriString(OFFERWALL_URL)
                .queryParam("appId", "{appId}")
                .queryParam("userId", "{userId}")
                .queryParam("ip", "{ip}")
                .queryParam("userAgent", "{userAgent}")
                .queryParam("limit", LIMIT)
                .encode()
                .buildAndExpand(Map.of(
                        "appId", offerwallPublicKey,
                        "userId", Long.toString(userId),
                        "ip", ip,
                        "userAgent", userAgent))
                .toUri();
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Api-Key", offerwallSecretKey);

        JsonNode response = call("Offerwall.GG", uri, HttpMethod.GET, new HttpEntity<>(headers));

        List<PartnerAd> ads = new ArrayList<>();
        for (JsonNode item : response.path("data").path("tasks")) {
            addIfValid(ads, "offerwall.gg",
                    item.path("title"), item.path("description"), item.path("image"),
                    item.path("durationSeconds"), item.path("reward"), item.path("startUrl"));
        }
        return ads;
    }

    private JsonNode call(String provider, URI uri, HttpMethod method, HttpEntity<?> request) {
        try {
            JsonNode body = client.exchange(uri, method, request, JsonNode.class).getBody();
            if (body != null) {
                return body;
            }
            log.warn("{} returned an empty ad list response", provider);
        } catch (RestClientResponseException exception) {
            log.warn("{} ad list rejected: HTTP {}", provider, exception.getStatusCode().value());
        } catch (RestClientException exception) {
            // The exception message can contain the request URL, which carries the user's IP address.
            log.warn("Unable to load {} ads ({})", provider, exception.getClass().getSimpleName());
        }
        return MissingNode.getInstance();
    }

    private void addIfValid(
            List<PartnerAd> ads, String host, JsonNode title, JsonNode description, JsonNode image,
            JsonNode duration, JsonNode reward, JsonNode url) {
        int points = wholePoints(reward.asText());
        // Callbacks round rewards down, so a visit worth less than one point would pay nothing.
        if (points < 1 || title.asText().isBlank() || !isHttpsUrl(url.asText(), host)) {
            return;
        }
        String imageUrl = isHttpsUrl(image.asText(), null) ? image.asText() : null;
        ads.add(new PartnerAd(
                title.asText(), description.asText(""), imageUrl,
                Math.max(0, duration.asInt()), points, url.asText()));
    }

    private int wholePoints(String reward) {
        try {
            return new BigDecimal(reward).setScale(0, RoundingMode.DOWN).intValueExact();
        } catch (NumberFormatException | ArithmeticException exception) {
            return 0;
        }
    }

    private boolean isHttpsUrl(String value, String requiredHost) {
        try {
            URI uri = URI.create(value);
            return "https".equalsIgnoreCase(uri.getScheme())
                    && uri.getHost() != null
                    && (requiredHost == null || uri.getHost().equalsIgnoreCase(requiredHost));
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private static class NoRedirectRequestFactory extends SimpleClientHttpRequestFactory {
        @Override
        protected void prepareConnection(HttpURLConnection connection, String httpMethod) throws IOException {
            super.prepareConnection(connection, httpMethod);
            connection.setInstanceFollowRedirects(false);
        }
    }
}
