package com.soa.spiriponzi.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

import com.soa.spiriponzi.model.PromoCode;
import com.soa.spiriponzi.model.User;
import com.soa.spiriponzi.repository.ClaimRepository;
import com.soa.spiriponzi.repository.PromoCodeRedemptionRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@RequiredArgsConstructor
@Slf4j
public class WeeklyRecapCampaignService {
    private static final ZoneId RECAP_ZONE = ZoneId.of("Europe/Rome");
    private static final LocalTime SEND_TIME = LocalTime.of(17, 0);
    private static final DateTimeFormatter PROMO_EXPIRY_FORMAT =
            DateTimeFormatter.ofPattern("MMMM d, yyyy 'at' h:mm a z", Locale.ENGLISH);

    private final ClaimRepository claimRepository;
    private final PromoCodeRedemptionRepository redemptionRepository;
    private final PromoCodeService promoCodeService;
    private final UserService userService;
    private final Clock clock;

    @Value("${app.public-base-url:https://www.spiriponzi.cloud}")
    private String publicBaseUrl;

    public Campaign prepareCurrentWeek() {
        LocalDate weekStartingOn = LocalDate.now(clock.withZone(RECAP_ZONE)).with(DayOfWeek.MONDAY);
        LocalDate sunday = weekStartingOn.plusDays(6);
        LocalDateTime start = toServerLocalDateTime(weekStartingOn, LocalTime.MIDNIGHT);
        LocalDateTime end = toServerLocalDateTime(sunday, SEND_TIME);
        Map<Long, Double> weeklyPoints = new HashMap<>();
        claimRepository.findWeeklyPointsForEnabledUsers(start, end)
                .forEach(total -> weeklyPoints.merge(total.getUserId(), total.getPoints(), Double::sum));
        redemptionRepository.findWeeklyRedeemedPointsForEnabledUsers(start, end)
                .forEach(total -> weeklyPoints.merge(
                        total.getUserId(), total.getPoints().doubleValue(), Double::sum));

        int deletedPromoCodes = promoCodeService.deleteExpiredWeeklyRecapCodes();
        if (deletedPromoCodes > 0) {
            log.info("Deleted {} expired weekly recap promo codes", deletedPromoCodes);
        }
        PromoCode promoCode = promoCodeService.createWeeklyRecapCode(weekStartingOn);
        String promoExpiry = promoCode.getExpiresAt().atZone(RECAP_ZONE).format(PROMO_EXPIRY_FORMAT);
        String baseUrl = publicBaseUrl.replaceAll("/+$", "");
        String promotionsUrl = UriComponentsBuilder.fromUriString(baseUrl)
                .path("/promotions")
                .build()
                .toUriString();
        return new Campaign(weekStartingOn, Map.copyOf(weeklyPoints), promoCode.getCode(),
                promoExpiry, promotionsUrl, baseUrl);
    }

    public RecapValues forUser(User user, Campaign campaign) {
        String referralCode = userService.getOrCreateReferralCode(user.getId());
        String referralUrl = UriComponentsBuilder.fromUriString(campaign.baseUrl())
                .path("/affiliate/click/{code}")
                .buildAndExpand(referralCode)
                .toUriString();
        String points = BigDecimal.valueOf(campaign.weeklyPoints().getOrDefault(user.getId(), 0.0))
                .stripTrailingZeros()
                .toPlainString();
        return new RecapValues(campaign.weekStartingOn().toString(), points, campaign.promoCode(),
                campaign.promoCodeExpiresAt(), campaign.promotionsUrl(), referralUrl);
    }

    public RecapValues forTest(Campaign campaign) {
        String testReferralUrl = UriComponentsBuilder.fromUriString(campaign.baseUrl())
                .path("/affiliate/click/{code}")
                .buildAndExpand("TESTREF")
                .toUriString();
        return new RecapValues(campaign.weekStartingOn().toString(), "0", campaign.promoCode(),
                campaign.promoCodeExpiresAt(), campaign.promotionsUrl(), testReferralUrl);
    }

    private LocalDateTime toServerLocalDateTime(LocalDate date, LocalTime time) {
        return date.atTime(time)
                .atZone(RECAP_ZONE)
                .withZoneSameInstant(ZoneId.systemDefault())
                .toLocalDateTime();
    }

    public record Campaign(
            LocalDate weekStartingOn,
            Map<Long, Double> weeklyPoints,
            String promoCode,
            String promoCodeExpiresAt,
            String promotionsUrl,
            String baseUrl) {}

    public record RecapValues(
            String weekStartingOn,
            String pointsEarned,
            String promoCode,
            String promoCodeExpiresAt,
            String promotionsUrl,
            String referralUrl) {
        public Map<String, String> asTemplateValues() {
            return Map.of(
                    "weekStartingOn", weekStartingOn,
                    "pointsEarned", pointsEarned,
                    "promoCode", promoCode,
                    "promoCodeExpiresAt", promoCodeExpiresAt,
                    "promotionsUrl", promotionsUrl,
                    "referralUrl", referralUrl);
        }
    }
}
