package com.soa.spiriponzi.controller;

import java.math.BigDecimal;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.soa.spiriponzi.config.SecurityConfig;
import com.soa.spiriponzi.config.CaptchaSettings;
import com.soa.spiriponzi.dto.DailyClaimPointDto;
import com.soa.spiriponzi.service.AffiliateService;
import com.soa.spiriponzi.controller.AffiliateController;
import com.soa.spiriponzi.model.User;
import com.soa.spiriponzi.model.UserStats;
import com.soa.spiriponzi.model.WithdrawRequest;
import com.soa.spiriponzi.repository.AdRepository;
import com.soa.spiriponzi.repository.ClaimRepository;
import com.soa.spiriponzi.repository.UserRepository;
import com.soa.spiriponzi.repository.WithdrawRepository;
import com.soa.spiriponzi.service.WithdrawServiceImpl;
import com.soa.spiriponzi.service.UserService;
import com.soa.spiriponzi.service.OfferwallService;
import com.soa.spiriponzi.service.CaptchaService;
import com.soa.spiriponzi.service.ADService;
import com.soa.spiriponzi.service.CloudflareAnalyticsService;
import com.soa.spiriponzi.service.TheoremReachCallbackService;
import com.soa.spiriponzi.service.ClaimService;
import com.soa.spiriponzi.service.RenderService;
import com.soa.spiriponzi.service.AdminEmailService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(value = {AdminController.class, AuthController.class, AdController.class, WihdrawController.class,
        AffiliateController.class, EarnwallPostbackController.class, ClaimController.class, AdminEmailController.class},
        properties = "cloudflare.web-analytics.token=test-cloudflare-token")
@Import(SecurityConfig.class)
class AdminWithdrawalWebTest {
    @Autowired private MockMvc mvc;
    @MockBean private UserDetailsService userDetailsService;
    @MockBean private UserRepository users;
    @MockBean private AdRepository ads;
    @MockBean private ClaimRepository claims;
    @MockBean private ClaimService claimService;
    @MockBean private WithdrawRepository withdrawals;
    @MockBean private WithdrawServiceImpl service;
    @MockBean private UserService userService;
    @MockBean private AdminEmailService adminEmailService;
    @MockBean private OfferwallService offerwallService;
    @MockBean private CaptchaService captchaService;
    @MockBean private CloudflareAnalyticsService cloudflareAnalyticsService;
    @MockBean private RenderService renderService;
    @MockBean private ADService adService;
    @MockBean private com.soa.spiriponzi.service.PartnerAdService partnerAdService;
    @MockBean private AffiliateService affiliateService;
    @MockBean private TheoremReachCallbackService theoremReachCallbackService;
    @MockBean(name = "captchaSettings") private CaptchaSettings captchaSettings;

    private MockHttpSession session(String role) {
        return session(role, "test");
    }

    @Test
    void adminEmailComposerListsEnabledUsersAndSupportsFixedRecipientTest() throws Exception {
        when(adminEmailService.enabledRecipients()).thenReturn(
                List.of(User.builder().id(7L).email("subscriber@example.com").enabled(true).build()));
        MockHttpSession adminSession = session("ROLE_ADMIN");

        String html = mvc.perform(get("/admin/emails").session(adminSession)
                        .flashAttr("message", "Email inviata"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(html.contains("subscriber@example.com"));
        assertTrue(html.contains("pierpaolo.ppdd@gmail.com"));
        assertTrue(html.contains("Steam cards and Spiriponzi Runner"));
        assertTrue(html.contains("id=\"resultModal\""));
        assertTrue(html.contains("Email inviata"));
        assertFalse(html.contains("class=\"alert"));

        mvc.perform(post("/admin/emails/test").session(adminSession).with(csrf())
                        .param("template", "updates").param("subject", "Test subject").param("body", "Test body"))
                .andExpect(status().is3xxRedirection());
        verify(adminEmailService).sendTest("updates", "Test subject", "Test body");

        mvc.perform(get("/admin/emails").session(session("ROLE_USER")))
                .andExpect(status().isForbidden());
    }

    private MockHttpSession session(String role, String email) {
        MockHttpSession session = new MockHttpSession();
        var auth = new UsernamePasswordAuthenticationToken(email, "unused",
                List.of(new SimpleGrantedAuthority(role)));
        session.setAttribute("SPRING_SECURITY_CONTEXT", new SecurityContextImpl(auth));
        return session;
    }

    @Test
    void homeRoutesRenderAadsAdvertisement() throws Exception {
        for (String path : List.of("/", "/index")) {
            String html = mvc.perform(get(path).servletPath(path.equals("/") ? "" : path))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertTrue(html.contains("data-aa=\"2462874\""));
            assertTrue(html.contains("src=\"https://acceptable.a-ads.com/2462874/?size=Adaptive\""));
            assertTrue(html.contains("Bitcoin (BTC), Ethereum (ETH), or PayPal (EUR)"));
            assertTrue(html.contains("test-cloudflare-token"));
            assertFalse(html.contains("c2808f7f420f4a5eb6bda436de9790f7"));
        }
    }

    @Test
    void faqAndOfferwallRenderLazyAadsAdvertisements() throws Exception {
        String faq = mvc.perform(get("/faq").servletPath("/faq"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(faq.contains("data-aa=\"2462874\""));
        assertTrue(faq.contains("loading=\"lazy\" width=\"720\" height=\"150\""));
        assertTrue(faq.contains("Bitcoin (BTC), Ethereum (ETH), or PayPal (EUR)"));

        User user = User.builder().id(1L).email("test").userStats(UserStats.builder().build()).build();
        when(userService.findByEmail("test")).thenReturn(user);
        when(offerwallService.isEarnwallConfigured()).thenReturn(true);
        when(offerwallService.getEarnwallPlacementKey()).thenReturn("placement-key");
        when(offerwallService.createEarnwallWallUrl("1"))
                .thenReturn("https://earnwall.net/offerwall/placement-key/1");
        String offerwall = mvc.perform(get("/offerwall").servletPath("/offerwall")
                        .session(session("ROLE_USER")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(offerwall.contains("data-aa=\"2462874\""));
        assertTrue(offerwall.contains("loading=\"lazy\" width=\"720\" height=\"150\""));
        assertTrue(offerwall.contains("<h2 class=\"h5 text-gray-800\">Offerwall.GG</h2>"));
        assertTrue(offerwall.contains("<strong>Complete offers to earn points."));
        assertTrue(offerwall.contains("<earnwall-offers"));
        assertTrue(offerwall.contains("placement=\"placement-key\""));
        assertTrue(offerwall.contains("user-id=\"1\""));
        assertTrue(offerwall.contains("https://earnwall.net/assets/js/earnwall-widget.js?v=3"));
        assertFalse(offerwall.contains("Postback URL to configure in EarnWall"));
        int promoCodeLink = offerwall.indexOf("href=\"/promotions\"");
        int supportLink = offerwall.indexOf("href=\"/support\"");
        assertTrue(promoCodeLink >= 0 && promoCodeLink < supportLink);
        assertTrue(promoCodeLink == offerwall.lastIndexOf("href=\"/promotions\""));
    }

    @Test
    void ponziUniversityIsPublicIndexableAndDiscoverable() throws Exception {
        String html = mvc.perform(get("/ponzi-university").servletPath("/ponzi-university"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertTrue(html.contains("<meta name=\"robots\" content=\"index, follow\">"));
        assertFalse(html.contains("noindex"));
        assertTrue(html.contains("https://www.spiriponzi.cloud/ponzi-university"));
        assertTrue(html.contains("<html lang=\"en\""));
        assertTrue(html.contains("Ten case studies"));
        assertTrue(html.contains("Bernard Madoff"));
        assertTrue(html.contains("Finiko"));
        assertTrue(html.contains("approximately $17.5 billion in net principal deposited"));
        assertTrue(html.contains("approximately $100 million"));
        assertTrue(html.contains("Kirill Doronin, Eduard Sabirov and Zygmunt Zygmuntovich"));
        assertTrue(html.contains("id=\"world-map-title\""));
        assertEquals(10, html.split("<a class=\"ponzi-world-marker", -1).length - 1);
        assertEquals(List.of("/ponzi-university#case-01", "/ponzi-university#case-02",
                "/ponzi-university#case-03", "/ponzi-university#case-04", "/ponzi-university#case-05",
                "/ponzi-university#case-06", "/ponzi-university#case-07", "/ponzi-university#case-08",
                "/ponzi-university#case-09", "/ponzi-university#case-10"), worldMarkerTargets(html));
        assertTrue(html.contains("href=\"#case-10\""));
        assertTrue(html.contains("data-aa=\"2462874\""));
        assertTrue(html.contains("src=\"https://acceptable.a-ads.com/2462874/?size=Adaptive\""));
        assertTrue(html.indexOf("class=\"my-4\"") > html.indexOf("</svg>"));

        String homepage = mvc.perform(get("/").servletPath(""))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(homepage.contains("href=\"/ponzi-university\""));

        assertTrue(mvc.perform(get("/universita-ponzi").servletPath("/universita-ponzi"))
                .andExpect(status().is3xxRedirection())
                .andReturn().getResponse().getRedirectedUrl().endsWith("/ponzi-university"));
    }

    @Test
    void scamExplorerIsPrivateAndLetsUsersExploreScamPatterns() throws Exception {
        mvc.perform(get("/scam-explorer").servletPath("/scam-explorer"))
                .andExpect(status().is3xxRedirection());

        User user = User.builder().id(1L).email("test").userStats(UserStats.builder().build()).build();
        when(userService.findByEmail("test")).thenReturn(user);
        String html = mvc.perform(get("/scam-explorer").servletPath("/scam-explorer")
                        .session(session("ROLE_USER")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertTrue(html.contains("<meta name=\"robots\" content=\"noindex, nofollow\">"));
        assertTrue(html.contains("<title>Spiriponzi - Scam Explorer</title>"));
        assertTrue(html.contains("Ponzi-style investment fraud"));
        assertTrue(html.contains("Phishing and impersonation"));
        assertTrue(html.contains("id=\"scamSearch\""));
        assertTrue(html.contains("id=\"scamCategory\""));
        assertTrue(html.contains("id=\"historicalCasesTitle\""));
        assertTrue(html.contains("Charles Ponzi"));
        assertTrue(html.contains("BitConnect"));
        assertTrue(html.contains("Finiko"));
        assertFalse(html.contains("/ponzi-university#case-"));
        List<String> expectedTargets = List.of("#pattern-ponzi", "#pattern-ponzi", "#pattern-ponzi",
                "#pattern-ponzi", "#pattern-ponzi", "#pattern-ponzi", "#pattern-ponzi",
                "#pattern-pyramid", "#pattern-crypto-returns", "#pattern-crypto-returns");
        assertEquals(expectedTargets, worldMarkerTargets(html));
        assertEquals(expectedTargets, listTargets(html, "ponzi-map"));
        assertEquals(expectedTargets, listTargets(html, "ponzi-world-legend"));
        for (String target : expectedTargets) {
            assertTrue(html.contains("id=\"" + target.substring(1) + "\""));
        }
        assertTrue(html.contains("Select a marker to explore a related pattern in Scam Explorer."));
        int topAd = html.indexOf("id=\"scamExplorerTopAd\"");
        int searchTools = html.indexOf("id=\"scamExplorerToolsTitle\"");
        int worldMap = html.indexOf("id=\"world-map-title\"");
        int bottomAd = html.indexOf("id=\"scamExplorerBottomAd\"");
        assertTrue(topAd >= 0 && topAd < searchTools);
        assertTrue(worldMap > searchTools && bottomAd > worldMap);
    }

    private List<String> worldMarkerTargets(String html) {
        return Pattern.compile("<a class=\"ponzi-world-marker[^\"]*\" href=\"([^\"]+)\"")
                .matcher(html).results().map(match -> match.group(1)).toList();
    }

    private List<String> listTargets(String html, String className) {
        Matcher list = Pattern.compile("<ol class=\"" + className + "\"[^>]*>(.*?)</ol>", Pattern.DOTALL)
                .matcher(html);
        assertTrue(list.find());
        return Pattern.compile("<li><a href=\"([^\"]+)\"").matcher(list.group(1))
                .results().map(match -> match.group(1)).toList();
    }

    @Test
    void earnwallPostbackIsPublicAndDoesNotRequireCsrf() throws Exception {
        mvc.perform(post("/earnwall/postback").servletPath("/earnwall/postback")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("subId", "10")
                        .param("transId", "earnwall-tx")
                        .param("reward", "15.9")
                        .param("status", "1")
                        .param("debug", "0")
                        .param("signature", "signed-value"))
                .andExpect(status().isOk());

        verify(offerwallService).processEarnwallCallback(
                "10", "earnwall-tx", "15.9", "1", "0", "signed-value");
    }

    @Test
    void rejectedEarnwallPostbackReturnsErrorWithoutRedirectingToLogin() throws Exception {
        doThrow(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "EarnWall signature is invalid"))
                .when(offerwallService).processEarnwallCallback(
                        "10", "earnwall-tx", "15.9", "1", "1", "invalid");

        mvc.perform(post("/earnwall/postback").servletPath("/earnwall/postback")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("subId", "10")
                        .param("transId", "earnwall-tx")
                        .param("reward", "15.9")
                        .param("status", "1")
                        .param("debug", "1")
                        .param("signature", "invalid"))
                .andExpect(status().isUnauthorized())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .content().string("Postback rejected"));
    }

    @Test
    void surveyShowsAAdsBeforeFooterWithoutResizingProviderIframes() throws Exception {
        User user = User.builder().id(1L).email("test").userStats(UserStats.builder().build()).build();
        when(userService.findByEmail("test")).thenReturn(user);

        String survey = mvc.perform(get("/survey").servletPath("/survey")
                        .session(session("ROLE_USER")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        int footer = survey.indexOf("<footer class=\"sticky-footer");
        int ad = survey.indexOf("src=\"https://acceptable.a-ads.com/2462874/?size=Adaptive\"");
        assertTrue(footer >= 0);
        assertTrue(ad >= 0 && ad < footer);
        assertTrue(survey.contains("data-aa=\"2462874\""));
        assertTrue(survey.contains(".survey-provider-card iframe {"));
        assertFalse(survey.contains("data-ad-slot=\"6698101758\""));
    }

    @Test
    void reportDisplaysChartsAndFollowsAcademyInSidebar() throws Exception {
        UserStats stats = UserStats.builder()
                .monthlyPoints(40)
                .annualPoints(120)
                .numberOfClaims(8)
                .withdrawals(2)
                .build();
        User user = User.builder().id(1L).email("test").userStats(stats).build();
        when(userService.findByEmail("test")).thenReturn(user);
        when(userService.findStatsByEmail("test")).thenReturn(stats);

        String report = mvc.perform(get("/report").servletPath("/report")
                        .session(session("ROLE_USER")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertTrue(report.contains("id=\"pointsByPeriodChart\""));
        assertTrue(report.contains("id=\"accountActivityChart\""));
        assertTrue(report.contains("Daily claim points"));
        assertTrue(report.contains("other reward sources may not appear here"));
        assertTrue(report.contains("report-ad-slot"));
        assertTrue(report.contains("height: 90px"));
        int bottomAdStart = report.lastIndexOf("<ins class=\"adsbygoogle report-ad-slot\"");
        int bottomAdEnd = report.indexOf("</ins>", bottomAdStart);
        assertTrue(bottomAdStart >= 0 && bottomAdEnd > bottomAdStart);
        assertFalse(report.substring(bottomAdStart, bottomAdEnd).contains("data-ad-format=\"auto\""));
        assertTrue(report.indexOf("href=\"/report\"") > report.indexOf("href=\"/academy\""));
    }

    @Test
    void monthlyPointsEndpointReturnsOnlyTheSignedInUsersData() throws Exception {
        when(claimService.findDailyClaimPointsForCurrentMonth("test"))
                .thenReturn(List.of(new DailyClaimPointDto(1, 25.0)));

        mvc.perform(get("/claims/monthly-points").servletPath("/claims/monthly-points")
                        .session(session("ROLE_USER")))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$[0].day").value(1))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$[0].points").value(25.0));

        verify(claimService).findDailyClaimPointsForCurrentMonth("test");
    }

    @Test
    void academyAdvertisementRemainsInDocumentFlowBeforeFooter() throws Exception {
        User user = User.builder().id(1L).email("test").userStats(UserStats.builder().build()).build();
        when(userService.findByEmail("test")).thenReturn(user);

        String academy = mvc.perform(get("/academy").servletPath("/academy")
                        .session(session("ROLE_USER")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        int advertisement = academy.indexOf("class=\"academy-ad-slot text-center\"");
        int footer = academy.indexOf("<footer class=\"sticky-footer");
        assertTrue(advertisement >= 0 && footer > advertisement);
        assertTrue(academy.contains("display: flow-root;"));
    }

    @Test
    void surfAndCreateAdsPagesRenderAadsAdvertisement() throws Exception {
        User user = User.builder().id(1L).email("test").userStats(UserStats.builder().build()).build();
        when(userService.findByEmail("test")).thenReturn(user);
        when(userService.findAdsByUser(1L)).thenReturn(List.of());
        when(adService.getProposedAds(1L)).thenReturn(List.of());

        for (String path : List.of("/surf-ads", "/create-ads")) {
            String html = mvc.perform(get(path).servletPath(path).session(session("ROLE_USER")))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertTrue(html.contains("data-aa=\"2462874\""));
            int firstAd = html.indexOf("data-aa=\"2462874\"");
            int lastAd = html.indexOf("data-aa=\"2462874\"", firstAd + 1);
            int adList = html.indexOf("class=\"card-body ad-container\"");
            assertTrue(firstAd < adList && adList < lastAd);
            assertTrue(html.contains("Ads with higher remaining budgets appear first"));
            if (path.equals("/surf-ads")) {
                int priorityNote = html.indexOf("Ads with higher remaining budgets appear first");
                assertTrue(priorityNote > 0 && priorityNote < adList);
            } else {
                assertTrue(html.contains("id=\"budget\""));
                assertTrue(html.contains("id=\"fundedViewsEstimate\""));
            }
            assertTrue(html.contains("data-ad-slot=\"2465731755\""));
        }
    }

    @Test
    void dashboardAdBlockNoticeIsNotDismissible() throws Exception {
        User user = User.builder().email("test").userStats(UserStats.builder().build()).build();
        when(userService.findByEmail("test")).thenReturn(user);

        String html = mvc.perform(get("/dashboard").servletPath("/dashboard").session(session("ROLE_USER")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(html.contains("class=\"nav-item d-none d-lg-block px-3 py-2 sidebar-ad\""));
        assertTrue(html.contains("data-ad-slot=\"2465731755\""));
        assertTrue(html.indexOf("Offerwall") < html.indexOf("data-ad-slot=\"2465731755\""));
        int quizHeading = html.indexOf("Crypto quick quiz");
        assertTrue(quizHeading >= 0);
        assertFalse(html.contains("data-ad-slot=\"6133283488\""));
        assertTrue(html.split(Pattern.quote("class=\"col-lg-6 mb-4 d-flex flex-column\""), -1).length - 1 >= 2);
        assertTrue(html.split(Pattern.quote("class=\"card shadow mb-4 flex-grow-1\""), -1).length - 1 >= 2);
        assertTrue(html.contains("new IntersectionObserver"));
        assertEquals(1, html.split(Pattern.quote("adsbygoogle.js?client=ca-pub-3177939731250769"), -1).length - 1);
        assertTrue(html.contains("id=\"themeToggle\""));
        assertTrue(html.contains("/css/user-dark-mode.css"));
        assertTrue(html.contains("spiriponzi.theme"));
        assertTrue(html.contains("class=\"claim-hourly-message text-center\""));
        int academyLink = html.indexOf("href=\"/academy\"");
        int networkHeading = html.indexOf("<div class=\"sidebar-heading\">Network</div>");
        int reportLink = html.indexOf("href=\"/report\"");
        int affiliateLink = html.indexOf("href=\"/affiliate\"");
        int scamExplorerLink = html.indexOf("href=\"/scam-explorer\"");
        int exploreMenu = html.indexOf("data-target=\"#collapsePages\"");
        int exploreEnd = html.indexOf("</li>", html.indexOf("id=\"collapsePages\""));
        int offerwallLink = html.indexOf("href=\"/offerwall\"");
        int dividerAfterOfferwall = html.indexOf("<hr class=\"sidebar-divider\">", offerwallLink);
        assertTrue(academyLink < offerwallLink && offerwallLink < reportLink
                && reportLink < dividerAfterOfferwall && dividerAfterOfferwall < networkHeading);
        assertTrue(networkHeading < exploreMenu && exploreMenu < affiliateLink
                && affiliateLink < scamExplorerLink && scamExplorerLink < exploreEnd);
        assertFalse(html.substring(exploreMenu, exploreEnd).contains("href=\"/report\""));
        int advertisement = html.indexOf("data-aa=\"2462874\"");
        int footer = html.indexOf("<footer class=\"sticky-footer");
        assertTrue(advertisement >= 0 && footer > advertisement);
        assertTrue(html.contains("loading=\"lazy\""));
        int modalStart = html.lastIndexOf("<div class=\"modal fade adblock-notice\"");
        int modalEnd = html.indexOf("<!-- Bootstrap core JavaScript-->", modalStart);
        assertTrue(modalStart >= 0);
        assertTrue(modalEnd > modalStart);
        String modal = html.substring(modalStart, modalEnd);
        assertTrue(modal.contains("data-backdrop=\"static\""));
        assertTrue(modal.contains("data-keyboard=\"false\""));
        assertTrue(modal.contains("Allow ads to continue"));
        assertTrue(modal.contains("Check again"));
        assertFalse(modal.contains("data-dismiss=\"modal\""));
    }

    @Test
    void rendersAdminPageAndRequiresCsrfForApproval() throws Exception {
        User user = User.builder().email("user@example.com")
                .userStats(UserStats.builder().annualPoints(100).build()).build();
        WithdrawRequest request = WithdrawRequest.builder().id(1L).user(user).amount(3000).status("PENDING")
                .currency("PAYPAL").destination("pay@example.com")
                .grossEur(new BigDecimal("0.50")).feeEur(new BigDecimal("0.10")).build();
        when(service.pendingRequests(0)).thenReturn(new PageImpl<>(List.of(request)));
        MockHttpSession session = session("ROLE_ADMIN");
        MvcResult page = mvc.perform(get("/admin/withdrawals").servletPath("/admin/withdrawals").session(session))
                .andExpect(status().isOk()).andReturn();
        String html = page.getResponse().getContentAsString();
        assertTrue(html.contains("pay@example.com"));
        assertTrue(html.contains("href=\"/img/favicon.ico\""));
        Matcher token = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"").matcher(html);
        assertTrue(token.find(), "The form must include a CSRF token");

        mvc.perform(post("/admin/withdrawals/1/approve").servletPath("/admin/withdrawals/1/approve").session(session))
                .andExpect(status().isForbidden());
        mvc.perform(post("/admin/withdrawals/1/approve").servletPath("/admin/withdrawals/1/approve")
                        .session(session).param("_csrf", token.group(1)))
                .andExpect(status().is3xxRedirection());
        verify(service).approve(1L);
    }

    @Test
    void adminDashboardShowsUserPointsAndPendingWithdrawals() throws Exception {
        User user = User.builder().id(8L).email("points@example.com")
                .userStats(UserStats.builder().annualPoints(1234).build()).build();
        WithdrawRequest pending = WithdrawRequest.builder().id(12L).user(user).amount(3000)
                .currency("PAYPAL").status("PENDING")
                .grossEur(new BigDecimal("0.50")).feeEur(new BigDecimal("0.10")).build();
        when(users.sumAnnualPoints()).thenReturn(1234L);
        when(users.findTop5ByOrderByIdDesc()).thenReturn(List.of(user));
        when(withdrawals.findByStatusInOrderByDateRequestAsc(
                List.of("PENDING"), PageRequest.of(0, 5)))
                .thenReturn(new PageImpl<>(List.of(pending)));

        MvcResult page = mvc.perform(get("/admin").servletPath("/admin").session(session("ROLE_ADMIN")))
                .andExpect(status().isOk()).andReturn();

        String html = page.getResponse().getContentAsString();
        assertTrue(html.contains("spiriponzi-mark.svg"));
        assertTrue(html.contains("1234 punti"));
        assertTrue(html.contains("Prelievi da approvare"));
        assertTrue(html.contains("points@example.com"));
        assertTrue(html.contains("Gestisci prelievi"));
        assertTrue(html.contains("Servizi Render"));
        assertTrue(html.contains("/admin/render/services"));
        assertTrue(html.contains("Web Analytics for spiriponzi.cloud"));
        assertTrue(html.contains("console Cloudflare completa"));
        assertTrue(html.contains("Account Analytics: Read"));
        assertTrue(html.contains("id=\"sidebarToggle\""));
        assertTrue(html.contains("id=\"sidebarToggleTop\""));
        assertTrue(html.contains("th:action=\"/logout\"") || html.contains("action=\"/logout\""));
        assertTrue(html.contains("aria-label=\"Esci\""));
        assertTrue(html.contains("fas fa-sign-out-alt"));
        assertFalse(html.contains("adminUserDropdown"));
        assertFalse(html.contains("fas fa-user-circle"));
        assertTrue(html.indexOf("render-heading") > html.indexOf("Prelievi da approvare"));
    }

    @Test
    void reportUsesSingularTitleAndRendersSidebarLogoAndAd() throws Exception {
        User user = User.builder().id(10L).email("test")
                .userStats(UserStats.builder().build()).build();
        when(userService.findByEmail("test")).thenReturn(user);

        String html = mvc.perform(get("/report").servletPath("/report").session(session("ROLE_USER")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertTrue(html.contains("<h1 class=\"h3 mb-0 text-gray-800\">Report</h1>"));
        assertFalse(html.contains(">Reports</h1>"));
        assertTrue(html.contains("href=\"/css/sb-admin-2.css\""));
        assertFalse(html.contains("/css/sb-admin-2.min.css"));
        assertTrue(html.contains("src=\"/img/spiriponzi-mark.svg\""));
        assertTrue(html.contains("class=\"nav-item d-none d-lg-block px-3 py-2 sidebar-ad\""));
        assertTrue(html.contains("data-ad-slot=\"2465731755\""));
    }

    @Test
    void affiliatePageShowsBannerCodeAndRewardProgress() throws Exception {
        User user = User.builder().id(10L).email("affiliate@example.test")
                .userStats(UserStats.builder().build()).build();
        when(userService.findByEmail("affiliate@example.test")).thenReturn(user);
        when(userService.getOrCreateReferralCode(10L)).thenReturn("AFFILIATE10");
        when(affiliateService.getStats(10L)).thenReturn(new AffiliateService.AffiliateStats(12, 0, 88));

        String html = mvc.perform(get("/affiliate").servletPath("/affiliate")
                        .session(session("ROLE_USER", "affiliate@example.test")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertTrue(html.contains("affiliate-banner.svg"));
        assertTrue(html.contains("/affiliate/click/AFFILIATE10"));
        assertTrue(html.contains("id=\"affiliateEmbedCode\""));
        assertTrue(html.contains("affiliate-instagram-story.svg"));
        assertTrue(html.contains("affiliate-facebook-banner.svg"));
        assertTrue(html.contains("facebook.com/sharer/sharer.php"));
        assertTrue(html.contains("Tracked link for your Instagram link sticker"));
        assertTrue(html.indexOf("id=\"socialBannerStatus\"") < html.indexOf("data-ad-slot=\"6698101758\""));
        assertTrue(html.indexOf("data-ad-slot=\"6698101758\"") > html.indexOf("affiliate-facebook-banner.svg"));
        assertTrue(html.contains("12"));
        assertTrue(html.contains("88"));
    }

    @Test
    void affiliateClickRedirectIsPublicAndCreatesVisitorCookie() throws Exception {
        String visitorToken = "A".repeat(43);
        when(affiliateService.trackClick("AFFILIATE10", null, null))
                .thenReturn(new AffiliateService.ClickResult(visitorToken, true, true, 1, 0));

        MvcResult result = mvc.perform(get("/affiliate/click/AFFILIATE10")
                        .servletPath("/affiliate/click/AFFILIATE10"))
                .andExpect(status().isFound())
                .andReturn();

        assertTrue(result.getResponse().getHeader("Location").contains("/register?ref=AFFILIATE10"));
        assertTrue(result.getResponse().getHeader("Set-Cookie").contains("HttpOnly"));
        verify(affiliateService).trackClick("AFFILIATE10", null, null);
    }

    @Test
    void renderServicesAreRestrictedToAdmins() throws Exception {
        when(renderService.listServices()).thenReturn(List.of(
                new RenderService.RenderServiceInfo("web", "web_service", "not_suspended")));
        mvc.perform(get("/admin/render/services").servletPath("/admin/render/services"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(get("/admin/render/services").servletPath("/admin/render/services").session(session("ROLE_USER")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/admin/render/services").servletPath("/admin/render/services").session(session("ROLE_ADMIN")))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("Cache-Control", "no-store"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$[0].name").value("web"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$[0].suspended").value("not_suspended"));
    }

    @Test
    void regularUserCannotAccessAdminWithdrawals() throws Exception {
        mvc.perform(get("/admin/withdrawals").servletPath("/admin/withdrawals").session(session("ROLE_USER")))
                .andExpect(status().isForbidden());
    }

    @Test
    void userPageRendersAndWithdrawalRequiresCsrfAndCaptcha() throws Exception {
        User user = User.builder().email("test").paypalEmail("pay@example.com")
                .userStats(UserStats.builder().annualPoints(3000).build()).build();
        when(userService.findByEmail("test")).thenReturn(user);
        when(captchaSettings.getSite()).thenReturn("test-site-key");
        when(captchaService.getReCaptchaSite()).thenReturn("production-site-key");
        when(captchaService.getReCaptchaSecret()).thenReturn("production-secret-key");
        MockHttpSession session = session("ROLE_USER");
        MvcResult page = mvc.perform(get("/withdraw-requests").servletPath("/withdraw-requests").session(session))
                .andExpect(status().isOk()).andReturn();
        String html = page.getResponse().getContentAsString();
        assertTrue(html.contains("PayPal"));
        assertTrue(html.contains("id=\"trustpilot-invitation\""));
        assertTrue(html.contains("href=\"https://it.trustpilot.com/review/spiriponzi.cloud\""));
        assertTrue(html.contains("Reviews are optional and do not affect fees or rewards."));
        assertTrue(html.contains("href=\"/img/favicon.ico\""));
        assertTrue(html.contains("data-paypal=\"pay@example.com\""));
        int adPosition = html.indexOf("data-ad-slot=\"6698101758\"");
        int formPosition = html.indexOf("id=\"withdraw-form\"");
        int firstSurfAdPosition = html.indexOf("data-aa=\"2462874\"");
        int secondSurfAdPosition = html.lastIndexOf("data-aa=\"2462874\"");
        int footerPosition = html.indexOf("<footer class=\"sticky-footer");
        assertTrue(adPosition >= 0 && adPosition < formPosition && formPosition < footerPosition,
                "The ad should stay above the withdrawal form and footer");
        assertTrue(firstSurfAdPosition >= 0 && firstSurfAdPosition < formPosition
                        && formPosition < secondSurfAdPosition && secondSurfAdPosition < footerPosition,
                "Surf Ads placements should appear above and below the withdrawal content");
        Matcher token = Pattern.compile("name=\"_csrf\" content=\"([^\"]+)\"").matcher(html);
        assertTrue(token.find(), "The page must expose a CSRF token for its request");
        String json = "{\"amount\":3000,\"currency\":\"PAYPAL\",\"destination\":\"pay@example.com\",\"captchaResponse\":\"captcha-token\"}";
        mvc.perform(post("/withdraws").servletPath("/withdraws").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isForbidden());
        mvc.perform(post("/withdraws").servletPath("/withdraws").session(session)
                        .header("X-CSRF-TOKEN", token.group(1))
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isOk());
        verify(captchaService).processResponse("captcha-token");
    }

    @Test
    void profileRendersShareLinksAndValidatesPaypalForAuthenticatedUser() throws Exception {
        String email = "user@example.com";
        User user = User.builder().id(1L).email(email).paypalEmail("pay@example.com")
                .userStats(UserStats.builder().annualPoints(3000).build()).build();
        when(userService.findByEmail(email)).thenReturn(user);
        when(userService.getOrCreateReferralCode(1L)).thenReturn("REF123");
        MockHttpSession session = session("ROLE_USER", email);
        MvcResult page = mvc.perform(get("/profile").servletPath("/profile").session(session))
                .andExpect(status().isOk()).andReturn();
        String html = page.getResponse().getContentAsString();
        assertTrue(html.contains("pay@example.com"));
        assertTrue(html.contains("href=\"/img/favicon.ico\""));
        assertTrue(html.contains("https://www.spiriponzi.cloud/register?ref=REF123"));
        assertTrue(html.contains("https://wa.me/"));
        assertTrue(html.contains("https://t.me/share/url"));
        assertTrue(html.contains("mailto:"));
        assertTrue(html.contains("https%3A%2F%2Fwww.spiriponzi.cloud%2Fregister%3Fref%3DREF123"));
        assertTrue(html.contains("id=\"frame\""));
        assertTrue(html.contains("data-aa=\"2462874\""));
        Matcher token = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"").matcher(html);
        assertTrue(token.find());

        MvcResult invalid = mvc.perform(post("/user-data").servletPath("/user-data").session(session)
                .param("_csrf", token.group(1)).param("email", email).param("paypalEmail", "not-an-email"))
                .andExpect(status().isOk()).andReturn();
        assertTrue(invalid.getResponse().getContentAsString().contains("Enter a valid PayPal email address"));
        assertTrue(invalid.getResponse().getContentAsString().contains("REF123"));
        mvc.perform(post("/user-data").servletPath("/user-data").session(session)
                .param("_csrf", token.group(1)).param("email", email)
                .param("paypalEmail", "a".repeat(245) + "@example.com"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(org.hamcrest.Matchers.containsString("PayPal email must be at most 254 characters")));
        verify(userService, never()).updateUser(any());

        mvc.perform(post("/user-data").servletPath("/user-data").session(session)
                .param("_csrf", token.group(1)).param("email", "other@example.com")
                .param("paypalEmail", "pay@example.com")).andExpect(status().isForbidden());
        verify(userService, never()).updateUser(any());

        mvc.perform(post("/user-data").servletPath("/user-data").session(session)
                .param("_csrf", token.group(1)).param("email", email).param("paypalEmail", "pay@example.com"))
                .andExpect(status().is3xxRedirection());
        org.mockito.ArgumentCaptor<com.soa.spiriponzi.dto.UpdateUserDto> captor =
                org.mockito.ArgumentCaptor.forClass(com.soa.spiriponzi.dto.UpdateUserDto.class);
        verify(userService).updateUser(captor.capture());
        assertTrue("pay@example.com".equals(captor.getValue().getPaypalEmail()));
    }

    @Test
    void reportPageRendersAadsBeforeTheReportContent() throws Exception {
        String email = "user@example.com";
        when(userService.findByEmail(email)).thenReturn(User.builder().email(email)
                .userStats(UserStats.builder().annualPoints(3000).build()).build());
        MvcResult page = mvc.perform(get("/report").servletPath("/report").session(session("ROLE_USER", email)))
                .andExpect(status().isOk()).andReturn();
        String html = page.getResponse().getContentAsString();

        assertTrue(html.indexOf("id=\"frame\"") < html.indexOf("h1 class=\"h3 mb-0 text-gray-800\">Report"));
        assertTrue(html.contains("data-aa=\"2462874\""));
    }

    @Test
    void faviconIsPubliclyAccessibleAndLoginPageReferencesIt() throws Exception {
        mvc.perform(get("/img/favicon.ico").servletPath("/img/favicon.ico"))
                .andExpect(status().isOk());
        MvcResult page = mvc.perform(get("/login").servletPath("/login"))
                .andExpect(status().isOk()).andReturn();
        assertTrue(page.getResponse().getContentAsString().contains("href=\"/img/favicon.ico\""));
        org.junit.jupiter.api.Assertions.assertFalse(page.getResponse().getContentAsString().contains("Sign in with Google"));
    }

    @Test
    void gamesPageRendersActiveGamesRunnerAndAdvertisements() throws Exception {
        User user = User.builder().email("test").userStats(UserStats.builder().build()).build();
        when(userService.findByEmail("test")).thenReturn(user);
        MvcResult page = mvc.perform(get("/games").servletPath("/games").session(session("ROLE_USER")))
                .andExpect(status().isOk()).andReturn();
        String html = page.getResponse().getContentAsString();
        int claim = html.indexOf("id=\"gameClaimButton\"");
        int arcadeSection = html.indexOf("id=\"arcadeHub\"");
        int claimableSection = html.indexOf("id=\"gameHubTitle\"");
        assertTrue(claim >= 0);
        assertTrue(arcadeSection >= 0 && arcadeSection < claimableSection);
        String adUrl = "https://acceptable.a-ads.com/2462874/?size=Adaptive";
        assertEquals(2, html.split(java.util.regex.Pattern.quote(adUrl), -1).length - 1);
        assertTrue(html.contains("Active play games"));
        assertTrue(html.contains("60 minutes to earn 50 points"));
        assertTrue(html.contains("data-game-mode=\"stocks\""));
        assertTrue(html.contains("data-game-mode=\"crypto\""));
        assertTrue(html.contains("data-game-mode=\"runner\""));
        assertTrue(html.contains("id=\"coinRunnerCanvas\""));
        assertTrue(html.contains("id=\"runnerJumpButton\""));
        assertTrue(html.contains("id=\"runnerBrandScore\""));
        assertTrue(html.contains("id=\"runnerBreak\""));
        assertTrue(html.indexOf("/js/runner-character.js") < html.indexOf("/js/games.js"));
        assertTrue(html.contains("/img/spiriponzi-mark.svg"));
        assertTrue(html.contains("id=\"gamePauseButton\""));
        assertTrue(html.contains("id=\"gameProgressBar\""));
        assertTrue(html.contains("id=\"marketGame\""));
        assertTrue(html.contains("data-legacy-game=\"bubble-bubble\""));
        assertTrue(html.contains("data-legacy-game=\"soldier-attack-3\""));
        assertTrue(html.contains("data-legacy-game=\"neon-math\""));
        assertTrue(html.contains("data-legacy-game=\"galaxy-shooter\""));
        assertTrue(html.contains("id=\"legacyGameFrame\""));
        assertTrue(html.contains("id=\"stopArcadeGame\""));
        assertTrue(html.contains("50-point reward"));
        assertFalse(html.contains("src=\"https://cdn.htmlgames.com"));
        assertFalse(html.contains("gameClaimModal"));
        assertTrue(html.contains("name=\"_csrf\""));
        assertTrue(html.contains("name=\"_csrf_header\""));
        assertTrue(html.contains("/js/games.js"));
        assertTrue(html.contains("/css/games.css"));
        assertTrue(html.contains("data-ad-slot=\"2465731755\""));
        assertTrue(html.contains("adsbygoogle.js?client=ca-pub-3177939731250769"));
    }
}
