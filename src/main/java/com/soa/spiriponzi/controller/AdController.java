package com.soa.spiriponzi.controller;

import com.soa.spiriponzi.dto.ADDto;
import com.soa.spiriponzi.dto.UserADDto;
import com.soa.spiriponzi.dto.UserStatsDto;
import com.soa.spiriponzi.model.User;
import com.soa.spiriponzi.model.UserStats;
import com.soa.spiriponzi.service.ADService;
import com.soa.spiriponzi.service.PartnerAdService;
import com.soa.spiriponzi.service.PartnerAdService.PartnerAd;
import com.soa.spiriponzi.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.ResponseBody;

import java.util.List;

@RequiredArgsConstructor
@Controller
public class AdController {

    private final UserService userService;
    private final ADService adService;
    private final PartnerAdService partnerAdService;

    @GetMapping("/ads/partner/earnwall")
    @ResponseBody
    public List<PartnerAd> getEarnwallAds(HttpServletRequest request) {
        return partnerAdService.findEarnwallAds(currentUserId(), clientIp(request), userAgent(request));
    }

    @GetMapping("/ads/partner/offerwall")
    @ResponseBody
    public List<PartnerAd> getOfferwallAds(HttpServletRequest request) {
        return partnerAdService.findOfferwallAds(currentUserId(), clientIp(request), userAgent(request));
    }

    private long currentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return userService.findByEmail(authentication.getName()).getId();
    }

    // Behind the hosting proxy the remote address is not the visitor's, which providers need for targeting.
    private static String clientIp(HttpServletRequest request) {
        String cloudflareIp = request.getHeader("CF-Connecting-IP");
        if (cloudflareIp != null && !cloudflareIp.isBlank()) {
            return cloudflareIp.trim();
        }
        String forwardedFor = request.getHeader("X-Forwarded-For");
        if (forwardedFor != null && !forwardedFor.isBlank()) {
            return forwardedFor.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    private static String userAgent(HttpServletRequest request) {
        String userAgent = request.getHeader("User-Agent");
        if (userAgent == null) {
            return "";
        }
        return userAgent.substring(0, Math.min(userAgent.length(), 512));
    }

    @GetMapping("/create-ads")
    public String surfAds(Model model) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        final User user = userService.findByEmail(authentication.getName());
        model.addAttribute("user", user);
        model.addAttribute("ads", adService.getProposedAds(user.getId()));
        return "create-ads";
    }

    @PostMapping("/ads")
    @ResponseBody
    public UserStatsDto createUserAd(@RequestParam("idAd") Long idAd) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        final User user = userService.findByEmail(authentication.getName());
        userService.createUserAd(user, idAd);
        final UserStats userStats = userService.findStatsByEmail(authentication.getName());
        return UserStatsDto.builder()
                .annualPoints(userStats.getAnnualPoints())
                .monthlyPoints(userStats.getMonthlyPoints())
                .numberOfClaims(userStats.getNumberOfClaims())
                .withdrawals(userStats.getWithdrawals())
                .lastRequest(userStats.getLastRequest())
                .build();
    }

    @PostMapping("/ads/{idAd}/report-abuse")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reportAbuse(@PathVariable Long idAd) {
        adService.reportAbuse(idAd);
    }

    @GetMapping("/get-ads")
    @ResponseBody
    public List<UserADDto> getAds(Model model) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        final User user = userService.findByEmail(authentication.getName());
        model.addAttribute("user", user);
        return adService.findSurfedAdsByUser(user.getId());
    }

    @GetMapping("/ads/proposed")
    @ResponseBody
    public List<ADDto> getProposedAds() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        final User user = userService.findByEmail(authentication.getName());
        return adService.getProposedAds(user.getId());
    }
}
