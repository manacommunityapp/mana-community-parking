package com.manacommunity.parking.service;

import com.manacommunity.common.exception.InvalidInputException;
import com.manacommunity.common.security.TenantAccessGuard;
import com.manacommunity.common.user.security.UserPrincipal;
import com.manacommunity.parking.dto.ParkingVisitorPassRequest;
import com.manacommunity.parking.engine.AnprPlateNormalizer;
import com.manacommunity.parking.security.ParkingAccess;
import com.manacommunity.parking.enums.PassStatus;
import com.manacommunity.parking.enums.SlotStatus;
import com.manacommunity.parking.enums.SlotType;
import com.manacommunity.parking.enums.VehicleType;
import com.manacommunity.parking.model.ParkingSlot;
import com.manacommunity.parking.model.ParkingVisitorPass;
import com.manacommunity.parking.repository.ParkingSlotRepository;
import com.manacommunity.parking.repository.ParkingVisitorPassRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ParkingVisitorPassService {

    private final ParkingVisitorPassRepository passRepository;
    private final ParkingSlotRepository slotRepository;
    private final AnprPlateNormalizer plates;

    @Transactional
    public ParkingVisitorPass createVisitorPass(UserPrincipal caller, ParkingVisitorPassRequest req) {
        Long communityId = TenantAccessGuard.ownCommunityId(caller);
        String plate = plates.normalize(req.visitorVehiclePlate());
        if (plate.isEmpty()) {
            throw new InvalidInputException("visitorVehiclePlate must contain letters or digits");
        }
        if (!req.validFrom().isBefore(req.validUntil()) || !req.validUntil().isAfter(LocalDateTime.now())) {
            throw new InvalidInputException("validUntil must be in the future and later than validFrom");
        }
        // Residents host for their own flat; managers and guards may issue a pass for any flat.
        String flat = ParkingAccess.canSeeEveryone(caller) && req.hostFlatNumber() != null
                ? req.hostFlatNumber() : caller.getUser().getFlatNo();

        // Auto-assign visitor slot if available
        List<ParkingSlot> visitorSlots = slotRepository.findByCommunityIdAndSlotTypeAndStatus(
                communityId, SlotType.VISITOR_STANDARD, SlotStatus.AVAILABLE);

        Long assignedSlotId = visitorSlots.isEmpty() ? null : visitorSlots.get(0).getId();

        ParkingVisitorPass pass = ParkingVisitorPass.builder()
                .passToken("PASS-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase())
                .communityId(communityId)
                .hostResidentId(caller.getId())
                .hostFlatNumber(flat)
                .visitorName(req.visitorName())
                .visitorPhone(req.visitorPhone())
                .visitorVehiclePlate(plate) // as the gate cameras look it up
                .vehicleType(req.vehicleType() != null ? req.vehicleType() : VehicleType.VISITOR_CAR)
                .assignedSlotId(assignedSlotId)
                .validFrom(req.validFrom())
                .validUntil(req.validUntil())
                .status(PassStatus.ACTIVE)
                .build();

        return passRepository.save(pass);
    }

    @Transactional(readOnly = true)
    public List<ParkingVisitorPass> getResidentPasses(Long hostResidentId) {
        return passRepository.findByHostResidentIdOrderByValidFromDesc(hostResidentId);
    }
}
