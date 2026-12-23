package com.bentork.ev_system.service;

import com.bentork.ev_system.dto.request.AdminNotificationDTO;
import com.bentork.ev_system.mapper.AdminNotificationMapper;
import com.bentork.ev_system.model.Admin;
import com.bentork.ev_system.model.AdminNotification;
import com.bentork.ev_system.model.Order;
import com.bentork.ev_system.model.OrderStockRequirement;
import com.bentork.ev_system.model.Product;
import com.bentork.ev_system.repository.AdminNotificationRepository;
import com.bentork.ev_system.repository.AdminRepository;
import jakarta.persistence.EntityNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

import com.bentork.ev_system.service.interfaces.IAdminNotificationService;

@Service
public class AdminNotificationService implements IAdminNotificationService {

    private static final Logger log = LoggerFactory.getLogger(AdminNotificationService.class);

    private final AdminNotificationRepository notificationRepository;
    private final AdminRepository adminRepository;
    private final PushNotificationService pushService;

    // specific constructor injection is best practice
    public AdminNotificationService(AdminNotificationRepository notificationRepository,
            AdminRepository adminRepository,
            PushNotificationService pushService) {
        this.notificationRepository = notificationRepository;
        this.adminRepository = adminRepository;
        this.pushService = pushService;
    }

    // 🔔 CREATE notification for new user registration
    public void notifyNewUserRegistration(String userName) {
        List<Admin> admins = adminRepository.findByActiveTrue();

        for (Admin admin : admins) {
            AdminNotification notification = new AdminNotification();
            notification.setAdmin(admin);
            notification.setType("NEW_USER");
            notification.setMessage("New user registered: " + userName);
            notification.setRead(false);
            notification.setCreatedAt(LocalDateTime.now()); // Ensure timestamp is set

            notificationRepository.save(notification);

            // Trigger Push Notification
            sendPushSafely(admin, "New Registration", "New user registered: " + userName);
        }
    }

    // 📥 Get notifications by adminId (internal/legacy)
    @Override
    public List<AdminNotificationDTO> getNotificationsByAdminId(Long adminId) {
        return notificationRepository.findByAdminId(adminId)
                .stream()
                .map(AdminNotificationMapper::toDTO)
                .collect(Collectors.toList());
    }

    @Override
    public List<AdminNotificationDTO> getNotificationsForAdmin(Long targetAdminId, String currentAdminEmail) {
        Admin currentAdmin = requireAuthenticatedAdmin(currentAdminEmail);
        if (!currentAdmin.getId().equals(targetAdminId)) {
            throw new AccessDeniedException("You cannot access another admin's notifications");
        }
        return getNotificationsByAdminId(currentAdmin.getId());
    }

    @Override
    public List<AdminNotificationDTO> getMyNotifications(String currentAdminEmail) {
        Admin currentAdmin = requireAuthenticatedAdmin(currentAdminEmail);
        return getNotificationsByAdminId(currentAdmin.getId());
    }

    // ✅ Mark notification as read (internal/legacy)
    @Override
    public void markAsRead(Long notificationId) {
        AdminNotification notification = notificationRepository.findById(notificationId).orElse(null);
        if (notification != null) {
            notification.setRead(true);
            notificationRepository.save(notification);
        }
    }

    @Override
    public void markAsReadForAdmin(Long notificationId, String currentAdminEmail) {
        Admin currentAdmin = requireAuthenticatedAdmin(currentAdminEmail);
        AdminNotification notification = notificationRepository.findById(notificationId)
                .orElseThrow(() -> new EntityNotFoundException("Notification not found with ID: " + notificationId));

        if (notification.getAdmin() == null || !notification.getAdmin().getId().equals(currentAdmin.getId())) {
            throw new AccessDeniedException("You cannot mark another admin's notification as read");
        }

        notification.setRead(true);
        notificationRepository.save(notification);
    }

    @Override
    public void registerFcmTokenForAdmin(Long targetAdminId, String fcmToken, String currentAdminEmail) {
        if (fcmToken == null || fcmToken.trim().isEmpty()) {
            throw new IllegalArgumentException("Token cannot be empty");
        }
        Admin currentAdmin = requireAuthenticatedAdmin(currentAdminEmail);
        if (!currentAdmin.getId().equals(targetAdminId)) {
            throw new AccessDeniedException("You cannot register an FCM token for another admin");
        }
        currentAdmin.setFcmToken(fcmToken.trim());
        adminRepository.save(currentAdmin);
    }

    private Admin requireAuthenticatedAdmin(String currentAdminEmail) {
        if (currentAdminEmail == null || currentAdminEmail.trim().isEmpty()) {
            throw new AccessDeniedException("Authentication required");
        }
        Admin admin = adminRepository.findByEmail(currentAdminEmail)
                .or(() -> adminRepository.findByMobile(currentAdminEmail))
                .orElseThrow(() -> new AccessDeniedException("Authenticated admin account not found"));
        if (admin.getActive() != null && !admin.getActive()) {
            throw new AccessDeniedException("Admin account is deactivated");
        }
        return admin;
    }

    public void createSystemNotification(String message, String type) {
        List<Admin> admins = adminRepository.findByActiveTrue();

        for (Admin admin : admins) {
            AdminNotification notification = new AdminNotification();
            notification.setAdmin(admin);
            notification.setMessage(message);
            notification.setType(type);
            notification.setCreatedAt(LocalDateTime.now());
            notification.setRead(false);

            notificationRepository.save(notification);

            // Trigger Push Notification
            String title = "System Alert: " + type;
            sendPushSafely(admin, title, message);
        }
    }

    @Override
    public void notifyAdminsOfLostRequest(String entityType, Long entityId, String entityNumber, String title,
            String previousStage, String lostReason, Admin requestedBy) {
        try {
            List<Admin> admins = adminRepository.findByActiveTrue().stream()
                    .filter(a -> a.getRole() != null && "ADMIN".equalsIgnoreCase(a.getRole()))
                    .collect(Collectors.toList());

            String requesterName = requestedBy != null && requestedBy.getName() != null
                    ? requestedBy.getName()
                    : (requestedBy != null ? requestedBy.getEmail() : "Sales Executive");
            String type = "CRM_" + entityType.toUpperCase() + "_LOST_REQUEST";
            String message = String.format(
                    "Lost request for %s %s ('%s') from stage '%s' by %s. Reason: %s",
                    entityType, entityNumber, title, previousStage, requesterName, lostReason);

            for (Admin admin : admins) {
                AdminNotification notification = new AdminNotification();
                notification.setAdmin(admin);
                notification.setType(type);
                notification.setMessage(message);
                notification.setRead(false);
                notification.setCreatedAt(LocalDateTime.now());
                notificationRepository.save(notification);

                sendPushSafely(admin, "Lost Approval Request", message);
            }
        } catch (Exception e) {
            log.error("Failed to notify admins of lost request for {} {}: {}", entityType, entityNumber, e.getMessage());
        }
    }

    @Override
    public void notifyAdminOfLostDecision(Admin targetAdmin, String decision, String entityType, String entityNumber,
            String title, String targetStage, String reason, Admin decidedBy) {
        if (targetAdmin == null) {
            return;
        }
        try {
            String adminName = decidedBy != null && decidedBy.getName() != null
                    ? decidedBy.getName()
                    : (decidedBy != null ? decidedBy.getEmail() : "Admin");
            String type = "CRM_" + entityType.toUpperCase() + "_LOST_" + decision.toUpperCase();
            String message;
            if ("REVOKED".equalsIgnoreCase(decision)) {
                message = String.format(
                        "Lost status REVOKED for %s %s ('%s') by %s — moved back to '%s'%s",
                        entityType, entityNumber, title, adminName, targetStage,
                        reason != null ? ". Note: " + reason : "");
            } else {
                message = String.format(
                        "Lost request APPROVED for %s %s ('%s') by %s%s",
                        entityType, entityNumber, title, adminName,
                        reason != null ? ". Reason: " + reason : "");
            }

            AdminNotification notification = new AdminNotification();
            notification.setAdmin(targetAdmin);
            notification.setType(type);
            notification.setMessage(message);
            notification.setRead(false);
            notification.setCreatedAt(LocalDateTime.now());
            notificationRepository.save(notification);

            sendPushSafely(targetAdmin, "Lost Request " + decision, message);
        } catch (Exception e) {
            log.error("Failed to notify admin {} of lost decision for {} {}: {}",
                    targetAdmin.getId(), entityType, entityNumber, e.getMessage());
        }
    }

    @Override
    public void notifyScmAdminsOfStockShortage(Order order, List<OrderStockRequirement> shortages) {
        if (order == null || shortages == null || shortages.isEmpty()) {
            return;
        }
        try {
            String summary = shortages.stream()
                    .map(s -> {
                        String name = s.getProduct() != null && s.getProduct().getName() != null
                                ? s.getProduct().getName()
                                : s.getProductDetails();
                        int available = s.getAvailableAtCheck() != null ? s.getAvailableAtCheck() : 0;
                        int required = s.getShortageQuantity() != null ? s.getShortageQuantity() : s.getRequiredQuantity();
                        if (available > 0) {
                            return required + " " + name + " (Available: " + available + ", Deficit: " + Math.max(0, required - available) + ")";
                        }
                        return required + " " + name + " (Out of stock)";
                    })
                    .collect(Collectors.joining(", "));
            String message = "Stock shortage for Order " + order.getOrderNumber() + ": Need " + summary + ".";
            notifyScmAndSuperAdmins("ORDER_STOCK_SHORTAGE", "Stock Shortage Alert", message);
        } catch (Exception e) {
            log.error("Failed to notify SCM admins of stock shortage for order {}: {}",
                    order.getOrderNumber(), e.getMessage());
        }
    }

    @Override
    public void notifyScmAdminsOfStockReplenishedForShortages(Product product, int receivedQty, int openShortageQty, int affectedOrders) {
        if (product == null || openShortageQty <= 0) {
            return;
        }
        try {
            String message = String.format(
                    "Stock received for '%s' (+%d). %d pending upcoming order(s) still need %d unit(s) — ready to fulfill.",
                    product.getName(), receivedQty, affectedOrders, openShortageQty);
            notifyScmAndSuperAdmins("ORDER_SHORTAGE_REPLENISHED", "Stock Ready for Shortages", message);
        } catch (Exception e) {
            log.error("Failed to notify SCM admins of stock replenishment for product {}: {}",
                    product.getId(), e.getMessage());
        }
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void notifyScmAdminsOfProductionShortage(Product product, int requestedQty, int availableQty,
            String orderNumber, String productionAdminEmail) {
        if (product == null) {
            return;
        }
        try {
            int deficit = Math.max(0, requestedQty - availableQty);
            String orderRef = (orderNumber != null && !orderNumber.isBlank()) ? " for Order " + orderNumber : "";
            String message = String.format(
                    "Production shortage%s: '%s' requested %d, available %d (Need %d more). Requested by %s.",
                    orderRef, product.getName(), requestedQty, availableQty, deficit,
                    productionAdminEmail != null ? productionAdminEmail : "Production Admin");
            notifyScmAndSuperAdmins("PRODUCTION_STOCK_SHORTAGE", "Production Material Shortage", message);
        } catch (Exception e) {
            log.error("Failed to notify SCM admins of production shortage for product {}: {}",
                    product.getId(), e.getMessage());
        }
    }

    private void notifyScmAndSuperAdmins(String type, String pushTitle, String message) {
        List<Admin> recipients = adminRepository.findByActiveTrue().stream()
                .filter(a -> a.getRole() != null
                        && ("SCM_ADMIN".equalsIgnoreCase(a.getRole()) || "ADMIN".equalsIgnoreCase(a.getRole())))
                .collect(Collectors.toList());

        for (Admin admin : recipients) {
            AdminNotification notification = new AdminNotification();
            notification.setAdmin(admin);
            notification.setType(type);
            notification.setMessage(message);
            notification.setRead(false);
            notification.setCreatedAt(LocalDateTime.now());
            notificationRepository.save(notification);

            sendPushSafely(admin, pushTitle, message);
        }
    }

    /**
     * Helper method to send push notifications without blocking or crashing the
     * flow.
     */
    private void sendPushSafely(Admin admin, String title, String body) {
        try {
            String token = admin.getFcmToken();
            if (token != null && !token.trim().isEmpty()) {
                pushService.sendNotification(token, title, body);
                log.debug("Push sent to admin: {}", admin.getId());
            }
        } catch (Exception e) {
            // Log error only; do not throw exception to preserve DB transaction
            log.error("Failed to send push to admin {}: {}", admin.getId(), e.getMessage());
        }
    }
}