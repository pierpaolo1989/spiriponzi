package com.soa.spiriponzi.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

class PartnerAdServiceTest {

    private final RestTemplate client = new RestTemplate();
    private final MockRestServiceServer server = MockRestServiceServer.createServer(client);
    private final PartnerAdService service =
            new PartnerAdService(client, "place", "earn-secret", "public", "wall-secret", true);

    @Test
    void earnwallKeepsOnlyPayingAdsHostedByTheProvider() {
        server.expect(requestTo("https://earnwall.net/api/ppc"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("X-EarnWall-Placement-Key", "place"))
                .andExpect(header("X-EarnWall-Secret-Key", "earn-secret"))
                .andExpect(jsonPath("$.user_id").value("7"))
                .andExpect(jsonPath("$.ip").value("198.51.100.27"))
                .andRespond(withSuccess("""
                        {"campaigns": [
                          {"title": "Paying", "reward": "2.90", "duration_seconds": 15,
                           "image_url": "javascript:alert(1)",
                           "visit_url": "https://earnwall.net/offerwall/ppc/visit?ppc_visit=a"},
                          {"title": "Too small", "reward": "0.50",
                           "visit_url": "https://earnwall.net/offerwall/ppc/visit?ppc_visit=b"},
                          {"title": "Foreign link", "reward": "5",
                           "visit_url": "https://earnwall.net.example.com/visit"}
                        ]}
                        """, MediaType.APPLICATION_JSON));

        var ads = service.findEarnwallAds(7, "198.51.100.27", "Browser");

        assertEquals(1, ads.size());
        assertEquals("Paying", ads.get(0).title());
        assertEquals(2, ads.get(0).points());
        assertEquals(null, ads.get(0).imageUrl());
        server.verify();
    }

    @Test
    void offerwallSendsVisitorContextAndReadsTrafficTasks() {
        server.expect(requestTo("https://offerwall.gg/api/v1/traffic?appId=public&userId=7"
                        + "&ip=198.51.100.27&userAgent=Mozilla%2F5.0%20%28X11%3B%20a%2Bb%29&limit=20"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("X-Api-Key", "wall-secret"))
                .andRespond(withSuccess("""
                        {"success": true, "data": {"tasks": [
                          {"title": "Visit shop", "reward": 14, "durationSeconds": 30,
                           "startUrl": "https://offerwall.gg/wall/public/click/1?userId=7"}
                        ]}}
                        """, MediaType.APPLICATION_JSON));

        var ads = service.findOfferwallAds(7, "198.51.100.27", "Mozilla/5.0 (X11; a+b)");

        assertEquals(14, ads.get(0).points());
        assertEquals(30, ads.get(0).durationSeconds());
        server.verify();
    }

    @Test
    void providerFailureYieldsNoAds() {
        server.expect(requestTo("https://earnwall.net/api/ppc")).andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertTrue(service.findEarnwallAds(7, "198.51.100.27", "Browser").isEmpty());
    }

    @Test
    void doesNotCallProvidersThatCannotCreditVisits() {
        var unconfigured = new PartnerAdService(client, "place", "", "public", "wall-secret", false);

        assertTrue(unconfigured.findEarnwallAds(7, "198.51.100.27", "Browser").isEmpty());
        assertTrue(unconfigured.findOfferwallAds(7, "198.51.100.27", "Browser").isEmpty());
        server.verify();
    }
}
