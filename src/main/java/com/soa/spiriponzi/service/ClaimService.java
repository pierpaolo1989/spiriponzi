package com.soa.spiriponzi.service;

import java.util.List;

import com.soa.spiriponzi.dto.ClaimDto;
import com.soa.spiriponzi.dto.DailyClaimPointDto;
import com.soa.spiriponzi.dto.GameClaimProgressDto;
import com.soa.spiriponzi.dto.UserStatsDto;

public interface ClaimService {
	
	ClaimDto startClaim(String email);
	long getClaimCooldownSeconds(String email);
	GameClaimProgressDto getGameClaimProgress(String email);
	GameClaimProgressDto recordGameActivity(String email, String gameMode, String direction);
	void stopGameActivity(String email);
	UserStatsDto startGameClaim(String email);
	UserStatsDto awardRunnerCoin(String email);
	List<ClaimDto> findByUser(String email);
	List<DailyClaimPointDto> findDailyClaimPointsForCurrentMonth(String email);

}
