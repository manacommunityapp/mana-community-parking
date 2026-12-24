package com.manacommunity.parking.service;

import com.manacommunity.common.exception.InvalidInputException;
import com.manacommunity.common.exception.ResourceNotFoundException;
import com.manacommunity.common.security.TenantAccessGuard;
import com.manacommunity.common.user.security.UserPrincipal;
import com.manacommunity.parking.dto.ParkingViolationDto;
import com.manacommunity.parking.engine.AnprPlateNormalizer;
import com.manacommunity.parking.engine.ParkingViolationEngine;
import com.manacommunity.parking.enums.ViolationStatus;
import com.manacommunity.parking.model.ParkingViolation;
import com.manacommunity.parking.model.ResidentVehicle;
import com.manacommunity.parking.repository.ParkingSlotRepository;
import com.manacommunity.parking.repository.ParkingViolationRepository;
import com.manacommunity.parking.repository.ResidentVehicleRepository;
import com.manacommunity.parking.security.ParkingAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class ParkingViolationService {

    /** Reports a manager has upheld. Only these raise the next fine: anyone can file a report. */
    private static final Set<ViolationStatus> UPHELD =
            Set.of(ViolationStatus.WARNING_ISSUED, ViolationStatus.FINED, ViolationStatus.PAID);

    private final ParkingViolationRepository violationRepository;
    private final ParkingSlotRepository slotRepository;
    private final ResidentVehicleRepository vehicleRepository;
    private final ParkingViolationEngine violationEngine;
    private final AnprPlateNormalizer plates;

    /** Managers and guards see every report; residents see their own and those about their vehicles. */
    @Transactional(readOnly = true)
    public List<ParkingViolationDto> getViolations(UserPrincipal caller) {
        Long communityId = TenantAccessGuard.ownCommunityId(caller);
        List<ParkingViolation> found;
        if (ParkingAccess.canSeeEveryone(caller)) {
            found = violationRepository.findByCommunityIdOrderByReportedAtDesc(communityId);
        } else {
            List<String> ownPlates = vehicleRepository.findByResidentIdAndActiveTrue(caller.getId()).stream()
                    .filter(vehicle -> communityId.equals(vehicle.getCommunityId()))
                    .map(ResidentVehicle::getLicensePlate).toList();
            found = violationRepository.findConcerning(communityId, caller.getId(), ownPlates);
        }
        return found.stream().map(violation -> toDto(violation, caller)).toList();
    }

    @Transactional
    public ParkingViolationDto reportViolation(UserPrincipal caller, ParkingViolationDto req) {
        Long communityId = TenantAccessGuard.ownCommunityId(caller);
        String plate = plates.normalize(req.licensePlate());
        if (plate.isEmpty()) {
            throw new InvalidInputException("licensePlate must contain letters or digits");
        }
        if (req.slotId() != null) {
            slotRepository.findById(req.slotId())
                    .filter(slot -> communityId.equals(slot.getCommunityId()))
                    .orElseThrow(() -> new ResourceNotFoundException("Parking slot not found: " + req.slotId()));
        }
        int upheld = violationRepository.countByCommunityIdAndLicensePlateAndStatusIn(communityId, plate, UPHELD);
        BigDecimal fine = violationEngine.calculateFine(req.violationType(), upheld);

        ParkingViolation v = ParkingViolation.builder()
                .communityId(communityId)
                .licensePlate(plate)
                .slotId(req.slotId())
                .violationType(req.violationType())
                .description(req.description())
                .fineAmount(fine)
                .status(ViolationStatus.REPORTED)
                .reportedByUserId(caller.getId())
                .photoUrl(req.photoUrl())
                .reportedAt(LocalDateTime.now())
                .build();
        return toDto(violationRepository.save(v), caller);
    }

    @Transactional
    public ParkingViolationDto resolveViolation(Long violationId, ViolationStatus status, UserPrincipal caller) {
        ParkingAccess.assertCanManage(caller);
        ParkingViolation v = violationRepository.findById(violationId)
                .filter(violation -> TenantAccessGuard.inSameCommunity(caller, violation.getCommunityId()))
                .orElseThrow(() -> new ResourceNotFoundException("Violation not found: " + violationId));
        v.setStatus(status);
        v.setResolvedAt(LocalDateTime.now());
        return toDto(violationRepository.save(v), caller);
    }

    /** A vehicle's owner is not told which neighbour reported it. */
    private ParkingViolationDto toDto(ParkingViolation v, UserPrincipal caller) {
        boolean showReporter = ParkingAccess.canSeeEveryone(caller) || caller.getId().equals(v.getReportedByUserId());
        return new ParkingViolationDto(
                v.getId(),
                v.getCommunityId(),
                v.getLicensePlate(),
                v.getSlotId(),
                v.getViolationType(),
                v.getDescription(),
                v.getFineAmount(),
                v.getStatus(),
                showReporter ? v.getReportedByUserId() : null,
                v.getPhotoUrl(),
                v.getReportedAt(),
                v.getResolvedAt()
        );
    }
}
