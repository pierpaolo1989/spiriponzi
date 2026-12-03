package com.soa.spiriponzi.dto;

public record GameClaimProgressDto(
        long activeSeconds,
        long requiredSeconds,
        long remainingSeconds,
        boolean claimReady) {
}
