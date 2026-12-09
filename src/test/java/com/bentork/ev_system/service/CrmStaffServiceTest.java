package com.bentork.ev_system.service;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.bentork.ev_system.dto.response.CrmStaffResponse;
import com.bentork.ev_system.model.Admin;
import com.bentork.ev_system.repository.AdminRepository;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CrmStaffServiceTest {

    @Mock
    private AdminRepository adminRepository;

    private CrmStaffService crmStaffService;

    private Admin superAdmin;
    private Admin salesAdmin;
    private Admin scmAdmin;
    private Admin inactiveSales;

    @BeforeEach
    void setUp() {
        crmStaffService = new CrmStaffService(adminRepository);

        superAdmin = new Admin();
        superAdmin.setId(1L);
        superAdmin.setName("Super Admin");
        superAdmin.setEmail("admin@bentork.com");
        superAdmin.setRole("ADMIN");
        superAdmin.setActive(true);

        salesAdmin = new Admin();
        salesAdmin.setId(2L);
        salesAdmin.setName("Anita Sales");
        salesAdmin.setEmail("anita@bentork.com");
        salesAdmin.setRole("SALES_ADMIN");
        salesAdmin.setActive(true);

        scmAdmin = new Admin();
        scmAdmin.setId(3L);
        scmAdmin.setName("Vikram SCM");
        scmAdmin.setEmail("scm@bentork.com");
        scmAdmin.setRole("SCM_ADMIN");
        scmAdmin.setActive(true);

        inactiveSales = new Admin();
        inactiveSales.setId(4L);
        inactiveSales.setName("Former Sales");
        inactiveSales.setEmail("former@bentork.com");
        inactiveSales.setRole("SALES_ADMIN");
        inactiveSales.setActive(false);
    }

    @Test
    @DisplayName("getCrmStaff returns only active ADMIN and SALES_ADMIN sorted by name")
    void testGetCrmStaff_FiltersToActiveCrmRoles() {
        when(adminRepository.findByActiveTrue()).thenReturn(List.of(superAdmin, salesAdmin, scmAdmin));

        List<CrmStaffResponse> all = crmStaffService.getCrmStaff(null, null);
        assertEquals(2, all.size());
        assertEquals("Anita Sales", all.get(0).getName());
        assertEquals("Super Admin", all.get(1).getName());

        List<CrmStaffResponse> onlySales = crmStaffService.getCrmStaff("SALES_ADMIN", null);
        assertEquals(1, onlySales.size());
        assertEquals(2L, onlySales.get(0).getId());

        List<CrmStaffResponse> searched = crmStaffService.getCrmStaff(null, "anita");
        assertEquals(1, searched.size());
        assertEquals("anita@bentork.com", searched.get(0).getEmail());

        assertThrows(IllegalArgumentException.class,
                () -> crmStaffService.getCrmStaff("SCM_ADMIN", null));
    }

    @Test
    @DisplayName("getCrmStaffById rejects inactive or non-CRM accounts")
    void testGetCrmStaffById_ValidatesActiveAndRole() {
        when(adminRepository.findById(2L)).thenReturn(Optional.of(salesAdmin));
        when(adminRepository.findById(3L)).thenReturn(Optional.of(scmAdmin));
        when(adminRepository.findById(4L)).thenReturn(Optional.of(inactiveSales));

        CrmStaffResponse found = crmStaffService.getCrmStaffById(2L);
        assertEquals("Anita Sales", found.getName());

        assertThrows(IllegalArgumentException.class, () -> crmStaffService.getCrmStaffById(3L));
        assertThrows(IllegalArgumentException.class, () -> crmStaffService.getCrmStaffById(4L));
    }

    @Test
    @DisplayName("resolveAssignableOwner rejects deactivated and non-CRM admins")
    void testResolveAssignableOwner() {
        when(adminRepository.findById(2L)).thenReturn(Optional.of(salesAdmin));
        when(adminRepository.findById(3L)).thenReturn(Optional.of(scmAdmin));
        when(adminRepository.findById(4L)).thenReturn(Optional.of(inactiveSales));

        assertSame(superAdmin, CrmStaffService.resolveAssignableOwner(adminRepository, null, superAdmin));
        assertSame(salesAdmin, CrmStaffService.resolveAssignableOwner(adminRepository, 2L, superAdmin));
        assertThrows(IllegalArgumentException.class,
                () -> CrmStaffService.resolveAssignableOwner(adminRepository, 3L, superAdmin));
        assertThrows(IllegalArgumentException.class,
                () -> CrmStaffService.resolveAssignableOwner(adminRepository, 4L, superAdmin));
    }
}
