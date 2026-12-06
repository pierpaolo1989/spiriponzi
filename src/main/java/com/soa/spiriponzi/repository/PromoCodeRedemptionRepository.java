package com.soa.spiriponzi.repository;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.soa.spiriponzi.model.PromoCodeRedemption;

public interface PromoCodeRedemptionRepository extends JpaRepository<PromoCodeRedemption, Long> {
    boolean existsByPromoCode_IdAndUser_Id(Long promoCodeId, Long userId);

    @Query("""
            select redemption.user.id as userId, sum(redemption.promoCode.points) as points
            from PromoCodeRedemption redemption
            where redemption.user.enabled = true
                and redemption.redeemedAt >= :start
                and redemption.redeemedAt < :end
            group by redemption.user.id
            """)
    List<WeeklyRedeemedPointsTotal> findWeeklyRedeemedPointsForEnabledUsers(
            @Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    interface WeeklyRedeemedPointsTotal {
        Long getUserId();
        Long getPoints();
    }

    @Modifying
    @Query("delete from PromoCodeRedemption redemption where redemption.promoCode.id = :promoCodeId")
    void deleteAllByPromoCodeId(@Param("promoCodeId") Long promoCodeId);
}
