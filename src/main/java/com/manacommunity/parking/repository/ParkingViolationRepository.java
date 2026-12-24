package com.manacommunity.parking.repository;

import com.manacommunity.parking.enums.ViolationStatus;
import com.manacommunity.parking.model.ParkingViolation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface ParkingViolationRepository extends JpaRepository<ParkingViolation, Long> {
    List<ParkingViolation> findByCommunityIdOrderByReportedAtDesc(Long communityId);
    int countByCommunityIdAndLicensePlateAndStatusIn(Long communityId, String licensePlate, Collection<ViolationStatus> statuses);

    @Query("""
            select v from ParkingViolation v
            where v.communityId = :communityId and (v.reportedByUserId = :userId or v.licensePlate in :plates)
            order by v.reportedAt desc""")
    List<ParkingViolation> findConcerning(Long communityId, Long userId, Collection<String> plates);

    List<ParkingViolation> findByCommunityIdAndStatus(Long communityId, ViolationStatus status);
}
