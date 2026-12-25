package com.soa.spiriponzi.controller;

import java.util.List;

import com.soa.spiriponzi.exception.ClaimException;
import com.soa.spiriponzi.exception.InvalidReCaptchaException;
import com.soa.spiriponzi.exception.ReCaptchaInvalidException;
import com.soa.spiriponzi.model.ErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.soa.spiriponzi.dto.ClaimDto;
import com.soa.spiriponzi.dto.DailyClaimPointDto;
import com.soa.spiriponzi.dto.GameClaimProgressDto;
import com.soa.spiriponzi.dto.UserStatsDto;
import com.soa.spiriponzi.service.CaptchaService;
import com.soa.spiriponzi.service.ClaimService;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;

@RestController
@RequiredArgsConstructor
@RequestMapping("/claims")
public class ClaimController {
	
    private final CaptchaService captchaService;
    private final ClaimService claimService;

    @PostMapping
    public ResponseEntity<?> startClaim(HttpServletRequest request) {
        String response = request.getParameter("g-recaptcha-response");
        try {
            captchaService.processResponse(response);
        } catch (InvalidReCaptchaException | ReCaptchaInvalidException e) {
            return ResponseEntity.badRequest()
                    .body(new ErrorResponse("InvalidReCaptcha", e.getMessage(), HttpStatus.BAD_REQUEST.value()));
        }
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        try {
        	ClaimDto claim = claimService.startClaim(authentication.getName());
            return ResponseEntity.ok(claim);
		} catch (ClaimException e) {
			return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
					.body(new ErrorResponse("ClaimCooldown", e.getMessage(), HttpStatus.TOO_MANY_REQUESTS.value()));
		}
    }

    @GetMapping("/status")
    public long getClaimCooldownSeconds() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return claimService.getClaimCooldownSeconds(authentication.getName());
    }

    @GetMapping("/game/status")
    public GameClaimProgressDto getGameClaimProgress() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return claimService.getGameClaimProgress(authentication.getName());
    }

    @PostMapping("/game/activity")
    public GameClaimProgressDto recordGameActivity(
            @RequestParam String gameMode,
            @RequestParam String direction) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return claimService.recordGameActivity(
                authentication.getName(), gameMode, direction);
    }

    @PostMapping("/game/stop")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void stopGameActivity() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        claimService.stopGameActivity(authentication.getName());
    }

    @PostMapping("/game")
    public UserStatsDto startGameClaim() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return claimService.startGameClaim(authentication.getName());
    }

    @PostMapping("/game/runner-coin")
    public UserStatsDto awardRunnerCoin() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return claimService.awardRunnerCoin(authentication.getName());
    }
    
    @GetMapping
    public ResponseEntity<List<ClaimDto>> getClaims() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        List<ClaimDto> claims = claimService.findByUser(authentication.getName());
        return ResponseEntity.ok(claims);
    }

    @GetMapping("/monthly-points")
    public List<DailyClaimPointDto> getMonthlyPoints() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return claimService.findDailyClaimPointsForCurrentMonth(authentication.getName());
    }

	
}
