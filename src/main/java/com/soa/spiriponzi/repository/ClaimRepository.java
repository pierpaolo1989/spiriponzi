package com.soa.spiriponzi.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.soa.spiriponzi.model.Claim;
import java.util.Optional;
import java.time.LocalDateTime;

public interface ClaimRepository  extends JpaRepository<Claim, Long> {

	List<Claim> findByUserEmail(String email);
	List<Claim> findTop10ByUserEmailOrderByDateRequestDesc(String email);
	List<Claim> findByUserEmailAndDateRequestBetweenOrderByDateRequestAsc(
			String email, LocalDateTime start, LocalDateTime end);
	boolean existsByUserEmailAndDateRequestBetween(String email, LocalDateTime start, LocalDateTime end);
	boolean existsByExternalTransactionId(String externalTransactionId);
	Optional<Claim> findByExternalTransactionId(String externalTransactionId);

	@Query("select coalesce(sum(c.amount), 0) from Claim c")
	double sumClaimAmounts();

	@Query("""
			select c.user.id as userId, sum(c.amount) as points
			from Claim c
			where c.user.enabled = true
				and c.dateRequest >= :start
				and c.dateRequest < :end
			group by c.user.id
			""")
	List<WeeklyPointsTotal> findWeeklyPointsForEnabledUsers(
			@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

	interface WeeklyPointsTotal {
		Long getUserId();
		Double getPoints();
	}
}
