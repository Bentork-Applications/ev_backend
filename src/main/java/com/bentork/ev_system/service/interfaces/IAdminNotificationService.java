package com.bentork.ev_system.service.interfaces;

import com.bentork.ev_system.dto.request.AdminNotificationDTO;
import com.bentork.ev_system.model.Admin;
import com.bentork.ev_system.model.Order;
import com.bentork.ev_system.model.OrderStockRequirement;
import com.bentork.ev_system.model.Product;

import java.util.List;

/**
 * Interface for admin notification operations.
 */
public interface IAdminNotificationService {
    void createSystemNotification(String message, String type);
    void notifyNewUserRegistration(String userName);
    List<AdminNotificationDTO> getNotificationsByAdminId(Long adminId);
    List<AdminNotificationDTO> getNotificationsForAdmin(Long targetAdminId, String currentAdminEmail);
    List<AdminNotificationDTO> getMyNotifications(String currentAdminEmail);
    void markAsRead(Long notificationId);
    void markAsReadForAdmin(Long notificationId, String currentAdminEmail);
    void registerFcmTokenForAdmin(Long targetAdminId, String fcmToken, String currentAdminEmail);
    void notifyAdminsOfLostRequest(String entityType, Long entityId, String entityNumber, String title,
            String previousStage, String lostReason, Admin requestedBy);
    void notifyAdminOfLostDecision(Admin targetAdmin, String decision, String entityType, String entityNumber,
            String title, String targetStage, String reason, Admin decidedBy);
    void notifyScmAdminsOfStockShortage(Order order, List<OrderStockRequirement> shortages);
    void notifyScmAdminsOfStockReplenishedForShortages(Product product, int receivedQty, int openShortageQty, int affectedOrders);
    void notifyScmAdminsOfProductionShortage(Product product, int requestedQty, int availableQty, String orderNumber, String productionAdminEmail);
}
