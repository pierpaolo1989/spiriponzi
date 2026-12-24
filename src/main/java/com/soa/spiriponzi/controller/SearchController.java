package com.soa.spiriponzi.controller;

import com.soa.spiriponzi.dto.ADDto;
import com.soa.spiriponzi.dto.SearchResultDto;
import com.soa.spiriponzi.model.User;
import com.soa.spiriponzi.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;
import java.util.Locale;

@Controller
@RequiredArgsConstructor
public class SearchController {

    private static final List<SearchResultDto> APP_PAGES = List.of(
            new SearchResultDto("Home", "Discover activities, games, rewards and information about the site.", "Page", "/"),
            new SearchResultDto("FAQ", "Find answers about how the site works, points, withdrawals and accounts.", "Page", "/faq"),
            new SearchResultDto("Terms and Conditions", "Read the site rules, eligibility, point and withdrawal conditions.", "Page", "/terms"),
            new SearchResultDto("Privacy", "Read the privacy policy, personal data and data protection information.", "Page", "/privacy"),
            new SearchResultDto("Ponzi University", "Explore ten historic financial frauds and the warning signs behind them.", "Page", "/ponzi-university"),
            new SearchResultDto("Dashboard", "Claim points, check your balance and see your account overview.", "Page", "/dashboard"),
            new SearchResultDto("Surf Ads", "Browse advertisements, view available ads and earn points.", "Page", "/surf-ads"),
            new SearchResultDto("Create Ads", "Create, submit and manage your own advertisements.", "Page", "/create-ads"),
            new SearchResultDto("Surveys", "Find partner surveys and questionnaires available to complete.", "Page", "/survey"),
            new SearchResultDto("Offerwall", "Complete partner offers and tasks to earn points and rewards.", "Page", "/offerwall"),
            new SearchResultDto("Withdraw", "Request a payout and review withdrawal options, Bitcoin, Ethereum or PayPal.", "Page", "/withdraw-requests"),
            new SearchResultDto("Reports", "Review your activity history, points and earnings.", "Page", "/report"),
            new SearchResultDto("Academy", "Learn about cryptocurrency, crypto and blockchain.", "Page", "/academy"),
            new SearchResultDto("Games", "Play games, quizzes and the runner to earn points.", "Page", "/games"),
            new SearchResultDto("Profile", "Manage your account, personal details, password and wallet.", "Page", "/profile"),
            new SearchResultDto("Affiliate", "Invite friends, share your referral code and explore the affiliate program.", "Page", "/affiliate"),
            new SearchResultDto("Promo Codes", "Redeem promotional codes and claim bonus points.", "Page", "/promotions"),
            new SearchResultDto("Support", "Contact support and send a request for help.", "Page", "/support")
    );

    private final UserService userService;

    @GetMapping("/search")
    public String search(@RequestParam(name = "q", defaultValue = "") String query, Model model) {
        String normalizedQuery = query.trim();
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        User user = userService.findByEmail(authentication.getName());

        List<SearchResultDto> pageResults = APP_PAGES.stream()
                .filter(page -> matches(page.getTitle(), page.getDescription(), normalizedQuery))
                .toList();
        List<SearchResultDto> adResults = userService.findAdsByUser(user.getId()).stream()
                .filter(ad -> matches(ad.getTitle(), normalizedQuery))
                .map(this::toSearchResult)
                .toList();

        model.addAttribute("user", user);
        model.addAttribute("query", normalizedQuery);
        model.addAttribute("pageResults", pageResults);
        model.addAttribute("adResults", adResults);
        model.addAttribute("resultCount", pageResults.size() + adResults.size());
        return "search";
    }

    private boolean matches(String title, String description, String query) {
        return !query.isBlank()
                && (containsIgnoreCase(title, query) || containsIgnoreCase(description, query));
    }

    private boolean matches(String title, String query) {
        return !query.isBlank() && containsIgnoreCase(title, query);
    }

    private boolean containsIgnoreCase(String value, String query) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT));
    }

    private SearchResultDto toSearchResult(ADDto ad) {
        String description = "Reward: " + ad.getReward() + " points · " + ad.getTimer() + " seconds";
        return new SearchResultDto(ad.getTitle(), description, "Surf ad", "/surf-ads#ad-" + ad.getId());
    }
}
