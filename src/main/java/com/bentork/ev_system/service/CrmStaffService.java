package com.bentork.ev_system.service;

import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.bentork.ev_system.dto.response.CrmStaffResponse;
import com.bentork.ev_system.model.Admin;
import com.bentork.ev_system.repository.AdminRepository;

import lombok.RequiredArgsConstructor;

/**
 * Provides CRM-scoped staff directory queries for lead, opportunity,
 * campaign, target, and activity assignment/filtering.
 */
@Service
@RequiredArgsConstructor
public class CrmStaffService {

    public static final Set<String> CRM_ELIGIBLE_ROLES = Set.of("SALES_ADMIN", "ADMIN");

    private final AdminRepository adminRepository;

    @Transactional(readOnly = true)
    public List<CrmStaffResponse> getCrmStaff(String roleFilter, String search) {
        String normalizedRole = (roleFilter != null && !roleFilter.trim().isEmpty())
                ? roleFilter.trim().toUpperCase()
                : null;

        if (normalizedRole != null && !CRM_ELIGIBLE_ROLES.contains(normalizedRole)) {
            throw new IllegalArgumentException("Invalid CRM staff role filter. Allowed: SALES_ADMIN, ADMIN");
        }

        String searchTerm = (search != null && !search.trim().isEmpty())
                ? search.trim().toLowerCase()
                : null;

        return adminRepository.findByActiveTrue().stream()
                .filter(this::isCrmEligible)
                .filter(admin -> normalizedRole == null || normalizedRole.equalsIgnoreCase(admin.getRole()))
                .filter(admin -> matchesSearch(admin, searchTerm))
                .sorted(Comparator
                        .comparing((Admin a) -> a.getName() != null ? a.getName().toLowerCase() : "")
                        .thenComparing(a -> a.getId() != null ? a.getId() : Long.MAX_VALUE))
                .map(CrmStaffResponse::fromEntity)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public CrmStaffResponse getCrmStaffById(Long id) {
        Admin admin = adminRepository.findById(id)
                .filter(a -> !Boolean.FALSE.equals(a.getActive()))
                .filter(this::isCrmEligible)
                .orElseThrow(() -> new IllegalArgumentException("CRM staff member not found with ID: " + id));
        return CrmStaffResponse.fromEntity(admin);
    }

    @Transactional(readOnly = true)
    public CrmStaffResponse getCurrentStaffProfile(String email) {
        if (email == null || email.trim().isEmpty()) {
            throw new IllegalArgumentException("Authenticated admin email is required");
        }
        Admin admin = adminRepository.findByEmailAndActiveTrue(email.trim())
                .filter(this::isCrmEligible)
                .orElseThrow(() -> new IllegalArgumentException("Active CRM staff profile not found"));
        return CrmStaffResponse.fromEntity(admin);
    }

    private boolean isCrmEligible(Admin admin) {
        return admin != null
                && admin.getRole() != null
                && CRM_ELIGIBLE_ROLES.contains(admin.getRole().trim().toUpperCase());
    }

    private boolean matchesSearch(Admin admin, String searchTerm) {
        if (searchTerm == null) {
            return true;
        }
        String name = admin.getName() != null ? admin.getName().toLowerCase() : "";
        String email = admin.getEmail() != null ? admin.getEmail().toLowerCase() : "";
        return name.contains(searchTerm) || email.contains(searchTerm);
    }

    /**
     * Resolves an optional target owner admin ID for CRM assignment, validating
     * that the admin exists, is active, and holds a CRM-eligible role.
     */
    public static Admin resolveAssignableOwner(AdminRepository adminRepository, Long ownerAdminId, Admin fallback) {
        if (ownerAdminId == null) {
            return fallback;
        }
        Admin target = adminRepository.findById(ownerAdminId)
                .orElseThrow(() -> new IllegalArgumentException("Owner admin not found with ID: " + ownerAdminId));
        if (Boolean.FALSE.equals(target.getActive())) {
            throw new IllegalArgumentException("Target owner admin account is deactivated");
        }
        if (target.getRole() != null && !CRM_ELIGIBLE_ROLES.contains(target.getRole().trim().toUpperCase())) {
            throw new IllegalArgumentException(
                    "Target admin does not hold a CRM role (SALES_ADMIN or ADMIN): " + target.getRole());
        }
        return target;
    }
}
