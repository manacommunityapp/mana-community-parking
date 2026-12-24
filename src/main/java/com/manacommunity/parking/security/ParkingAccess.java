package com.manacommunity.parking.security;

import com.manacommunity.common.exception.UnauthorizedActionException;
import com.manacommunity.common.security.TenantAccessGuard;
import com.manacommunity.common.user.security.UserPrincipal;
import org.springframework.security.core.GrantedAuthority;

import java.util.Set;

/** Who may run a society's parking. Callers check the community of the record separately. */
public final class ParkingAccess {

    private static final String MANAGE_PARKING = "Manage Parking";
    private static final Set<String> GUARDS = Set.of("ROLE_GUARD", "ROLE_SECURITY", "ROLE_SECURITY_GUARD",
            "ROLE_SECURITY_STAFF", "ROLE_SECURITY_HEAD");

    private ParkingAccess() {}

    public static boolean canManage(UserPrincipal caller) {
        return TenantAccessGuard.isManager(caller)
                || caller.getAuthorities().stream().anyMatch(a -> MANAGE_PARKING.equals(a.getAuthority()));
    }

    /** Managers and guards see whose car is where. Residents only see their own. */
    public static boolean canSeeEveryone(UserPrincipal caller) {
        return canManage(caller)
                || caller.getAuthorities().stream().map(GrantedAuthority::getAuthority).anyMatch(GUARDS::contains);
    }

    public static void assertCanManage(UserPrincipal caller) {
        if (!canManage(caller)) {
            throw new UnauthorizedActionException("Access denied: only parking managers can do this");
        }
    }
}
