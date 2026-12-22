package com.bentork.ev_system.service;

import com.bentork.ev_system.config.JwtUtil;
import com.bentork.ev_system.dto.request.AdminLoginRequest;
import com.bentork.ev_system.dto.request.AdminSignupRequest;
import com.bentork.ev_system.dto.request.JwtResponse;
import com.bentork.ev_system.dto.request.UpdateRoleRequest;
import com.bentork.ev_system.dto.response.AdminResponse;
import com.bentork.ev_system.dto.response.StaffCountResponse;
import com.bentork.ev_system.model.Admin;
import com.bentork.ev_system.repository.AdminRepository;
import com.bentork.ev_system.service.interfaces.IAdminAuthService;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AdminAuthService implements IAdminAuthService {

    private static final Set<String> ALLOWED_ROLES = Set.of(
            "ADMIN", "DEALER", "ADMIN_STAFF", "SALES_ADMIN", "PRODUCTION_ADMIN", "SCM_ADMIN");

    private final AdminRepository adminRepo;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authManager;
    private final JwtUtil jwtUtil;
    private final OtpService otpService;
    private final OtpDeliveryService otpDeliveryService;

    @Override
    public String register(AdminSignupRequest request) {
        if (!request.getPassword().equals(request.getConfirmPassword()))
            throw new IllegalArgumentException("Passwords do not match");
        if (adminRepo.existsByEmail(request.getEmail()))
            throw new IllegalArgumentException("Email already in use");

        Admin admin = new Admin();
        admin.setName(request.getName());
        admin.setEmail(request.getEmail());
        admin.setMobile(request.getMobile());
        admin.setPassword(passwordEncoder.encode(request.getPassword()));

        adminRepo.save(admin);

        return "Admin registered successfully";
    }

    @Override
    public JwtResponse login(AdminLoginRequest request) {
        // Resolve Admin table directly so a User sharing the same email/mobile cannot shadow Admin login
        String identifier = request.getEmailOrMobile();
        Admin admin = adminRepo.findByEmail(identifier)
                .or(() -> adminRepo.findByMobile(identifier))
                .orElse(null);

        if (admin != null) {
            if (admin.getActive() != null && !admin.getActive()) {
                throw new DisabledException("Your account has been deactivated. Please contact support.");
            }
            String role = admin.getRole();
            if (role == null || role.trim().isEmpty()) {
                throw new DisabledException("Your account role has not been assigned yet. Please contact an administrator.");
            }
            if (!passwordEncoder.matches(request.getPassword(), admin.getPassword())) {
                throw new BadCredentialsException("Invalid username or password");
            }
            UserDetails adminDetails = new org.springframework.security.core.userdetails.User(
                    admin.getEmail(),
                    admin.getPassword(),
                    List.of(new SimpleGrantedAuthority(role)));
            return new JwtResponse(jwtUtil.generateToken(adminDetails));
        }

        Authentication auth = authManager.authenticate(
                new UsernamePasswordAuthenticationToken(identifier, request.getPassword()));
        String token = jwtUtil.generateToken((UserDetails) auth.getPrincipal());
        return new JwtResponse(token);
    }

    @Override
    public List<AdminResponse> getAllAdmins() {
        return getAllAdmins(false);
    }

    @Override
    public List<AdminResponse> getAllAdmins(boolean includeInactive) {
        List<Admin> admins = includeInactive ? adminRepo.findAll() : adminRepo.findByActiveTrue();
        return admins.stream()
                .map(AdminResponse::fromEntity)
                .collect(Collectors.toList());
    }

    @Override
    public StaffCountResponse getStaffCount() {
        long adminCount = adminRepo.countAdminByRoleAndActiveTrue("ADMIN");
        long adminStaffCount = adminRepo.countAdminByRoleAndActiveTrue("ADMIN_STAFF");
        long salesAdminCount = adminRepo.countAdminByRoleAndActiveTrue("SALES_ADMIN");
        long productionAdminCount = adminRepo.countAdminByRoleAndActiveTrue("PRODUCTION_ADMIN");
        long scmAdminCount = adminRepo.countAdminByRoleAndActiveTrue("SCM_ADMIN");
        long dealerCount = adminRepo.countAdminByRoleAndActiveTrue("DEALER");

        long totalStaff = adminCount + adminStaffCount + salesAdminCount + productionAdminCount + scmAdminCount;
        long totalActiveAccounts = totalStaff + dealerCount;

        Map<String, Long> byRole = new LinkedHashMap<>();
        byRole.put("ADMIN", adminCount);
        byRole.put("ADMIN_STAFF", adminStaffCount);
        byRole.put("SALES_ADMIN", salesAdminCount);
        byRole.put("PRODUCTION_ADMIN", productionAdminCount);
        byRole.put("SCM_ADMIN", scmAdminCount);
        byRole.put("DEALER", dealerCount);

        return StaffCountResponse.builder()
                .totalStaff(totalStaff)
                .totalActiveAccounts(totalActiveAccounts)
                .adminCount(adminCount)
                .adminStaffCount(adminStaffCount)
                .salesAdminCount(salesAdminCount)
                .productionAdminCount(productionAdminCount)
                .scmAdminCount(scmAdminCount)
                .dealerCount(dealerCount)
                .byRole(byRole)
                .build();
    }

    @Override
    public String updateRole(UpdateRoleRequest request) {
        if (request == null || request.getAdminId() == null) {
            throw new IllegalArgumentException("Admin ID is required");
        }
        String normalizedRole = request.getRole() != null ? request.getRole().trim().toUpperCase() : "";
        if (!ALLOWED_ROLES.contains(normalizedRole)) {
            throw new IllegalArgumentException("Invalid role: " + request.getRole());
        }

        Admin adminToUpdate = adminRepo.findById(request.getAdminId())
                .orElseThrow(() -> new EntityNotFoundException("Admin not found"));

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getName() != null
                && adminToUpdate.getEmail() != null
                && adminToUpdate.getEmail().equalsIgnoreCase(auth.getName())
                && !"ADMIN".equals(normalizedRole)) {
            throw new IllegalArgumentException("Cannot remove your own ADMIN role");
        }

        adminToUpdate.setRole(normalizedRole);
        adminRepo.save(adminToUpdate);
        return "Role updated to " + normalizedRole + " for " + String.valueOf(request.getAdminId());
    }

    @Override
    public void sendOtp(String email) {
        if (!adminRepo.existsByEmail(email)) {
            throw new RuntimeException("Email not registered");
        }
        String otp = otpService.generateOtp(email);
        otpDeliveryService.sendOtp(email, otp);
    }

    @Override
    public void resetPassword(String email, String otp, String newPassword) {
        if (!otpService.validateOtp(email, otp)) {
            throw new IllegalArgumentException("Invalid or expired OTP");
        }
        Admin admin = adminRepo.findByEmail(email).orElseThrow(() -> new RuntimeException("Admin not found"));
        admin.setPassword(passwordEncoder.encode(newPassword));
        adminRepo.save(admin);
        otpService.clearOtp(email);
    }

    @Override
    public void deactivateAdmin(Long id) {
        Admin admin = adminRepo.findById(id)
                .orElseThrow(() -> new RuntimeException("Admin not found with ID: " + id));
        admin.setActive(false);
        adminRepo.save(admin);
    }

    @Override
    public void reactivateAdmin(Long id) {
        Admin admin = adminRepo.findById(id)
                .orElseThrow(() -> new RuntimeException("Admin not found with ID: " + id));
        admin.setActive(true);
        adminRepo.save(admin);
    }
}