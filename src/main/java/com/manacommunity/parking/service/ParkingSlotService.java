package com.manacommunity.parking.service;

import com.manacommunity.common.exception.ResourceNotFoundException;
import com.manacommunity.common.security.TenantAccessGuard;
import com.manacommunity.common.user.model.AppUser;
import com.manacommunity.common.user.repository.AppUserRepository;
import com.manacommunity.common.user.security.UserPrincipal;
import com.manacommunity.parking.dto.AllocateSlotRequest;
import com.manacommunity.parking.dto.ParkingSlotDto;
import com.manacommunity.parking.engine.AnprPlateNormalizer;
import com.manacommunity.parking.engine.ParkingAllocationEngine;
import com.manacommunity.parking.enums.SlotStatus;
import com.manacommunity.parking.enums.SlotType;
import com.manacommunity.parking.enums.VehicleType;
import com.manacommunity.parking.model.ParkingSlot;
import com.manacommunity.parking.repository.ParkingSlotRepository;
import com.manacommunity.parking.repository.ResidentVehicleRepository;
import com.manacommunity.parking.security.ParkingAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class ParkingSlotService {

    private final ParkingSlotRepository slotRepository;
    private final ResidentVehicleRepository vehicleRepository;
    private final AppUserRepository userRepository;
    private final ParkingAllocationEngine allocationEngine;
    private final AnprPlateNormalizer plates;

    @Transactional(readOnly = true)
    public List<ParkingSlotDto> getSlots(UserPrincipal caller) {
        return slotRepository.findByCommunityIdAndActiveTrue(TenantAccessGuard.ownCommunityId(caller)).stream()
                .map(slot -> toDto(slot, caller)).toList();
    }

    @Transactional(readOnly = true)
    public ParkingSlotDto getSlotById(Long slotId, UserPrincipal caller) {
        return toDto(slotFor(slotId, caller), caller);
    }

    @Transactional
    public ParkingSlotDto createSlot(UserPrincipal caller, ParkingSlotDto req) {
        Long communityId = TenantAccessGuard.resolveCommunityId(caller, req.communityId());
        ParkingAccess.assertCanManage(caller);
        ParkingSlot slot = ParkingSlot.builder()
                .communityId(communityId)
                .slotNumber(req.slotNumber())
                .tower(req.tower())
                .basementLevel(req.basementLevel())
                .slotType(req.slotType() != null ? req.slotType() : SlotType.RESIDENT_STANDARD)
                .allowedVehicleType(req.allowedVehicleType() != null
                        ? req.allowedVehicleType() : VehicleType.FOUR_WHEELER_SEDAN)
                .status(SlotStatus.AVAILABLE)
                .hasEvCharger(req.hasEvCharger() != null ? req.hasEvCharger() : false)
                .active(true)
                .build();
        return toDto(slotRepository.save(slot), caller);
    }

    /** Gives the best free slot to a resident of the manager's own society. */
    @Transactional
    public ParkingSlotDto allocateBestSlot(UserPrincipal caller, AllocateSlotRequest req) {
        Long communityId = TenantAccessGuard.ownCommunityId(caller);
        ParkingAccess.assertCanManage(caller);
        AppUser resident = userRepository.findById(req.residentId())
                .filter(user -> user.getCommunity() != null && communityId.equals(user.getCommunity().getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Resident not found: " + req.residentId()));

        List<ParkingSlot> availableSlots = slotRepository.findByCommunityIdAndStatus(communityId, SlotStatus.AVAILABLE);
        ParkingSlot bestSlot = allocationEngine.findBestSlot(availableSlots, req.vehicleType(), req.preferredTower())
                .orElseThrow(() -> new IllegalStateException("No compatible parking slot available for vehicle type " + req.vehicleType()));

        String plate = plates.normalize(req.licensePlate());
        bestSlot.setStatus(SlotStatus.OCCUPIED);
        bestSlot.setAllocatedResidentId(resident.getId());
        bestSlot.setAllocatedFlatNumber(req.flatNumber() == null || req.flatNumber().isBlank()
                ? resident.getFlatNo() : req.flatNumber());
        bestSlot.setCurrentVehiclePlate(plate.isEmpty() ? null : plate);
        bestSlot.setAllocatedAt(LocalDateTime.now());

        vehicleRepository.findByCommunityIdAndLicensePlateAndActiveTrue(communityId, plate)
                .filter(vehicle -> resident.getId().equals(vehicle.getResidentId()))
                .ifPresent(vehicle -> {
                    vehicle.setAllocatedSlotId(bestSlot.getId());
                    vehicleRepository.save(vehicle);
                });
        return toDto(slotRepository.save(bestSlot), caller);
    }

    @Transactional
    public ParkingSlotDto releaseSlot(Long slotId, UserPrincipal caller) {
        ParkingSlot slot = slotFor(slotId, caller);
        ParkingAccess.assertCanManage(caller);
        slot.setStatus(SlotStatus.AVAILABLE);
        slot.setAllocatedResidentId(null);
        slot.setAllocatedFlatNumber(null);
        slot.setCurrentVehiclePlate(null);
        slot.setAllocatedAt(null);
        return toDto(slotRepository.save(slot), caller);
    }

    /** Slots of another society are reported as missing, so that ids reveal nothing. */
    private ParkingSlot slotFor(Long slotId, UserPrincipal caller) {
        return slotRepository.findById(slotId)
                .filter(slot -> TenantAccessGuard.inSameCommunity(caller, slot.getCommunityId()))
                .orElseThrow(() -> new ResourceNotFoundException("Parking slot not found: " + slotId));
    }

    /** Residents see that a neighbour's slot is taken, but not by whom. */
    private ParkingSlotDto toDto(ParkingSlot s, UserPrincipal caller) {
        boolean showHolder = ParkingAccess.canSeeEveryone(caller) || caller.getId().equals(s.getAllocatedResidentId());
        return new ParkingSlotDto(
                s.getId(),
                s.getCommunityId(),
                s.getSlotNumber(),
                s.getTower(),
                s.getBasementLevel(),
                s.getSlotType(),
                s.getAllowedVehicleType(),
                s.getStatus(),
                showHolder ? s.getAllocatedResidentId() : null,
                showHolder ? s.getAllocatedFlatNumber() : null,
                showHolder ? s.getCurrentVehiclePlate() : null,
                s.getHasEvCharger(),
                showHolder ? s.getAllocatedAt() : null
        );
    }
}
