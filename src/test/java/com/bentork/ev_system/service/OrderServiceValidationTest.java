package com.bentork.ev_system.service;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.bentork.ev_system.dto.request.CreateOrderDTO;
import com.bentork.ev_system.dto.request.OrderItemDTO;
import com.bentork.ev_system.dto.response.OrderResponse;
import com.bentork.ev_system.enums.OrderStatus;
import com.bentork.ev_system.enums.PaymentStatus;
import com.bentork.ev_system.model.Order;
import com.bentork.ev_system.model.User;
import com.bentork.ev_system.repository.BatteryDataRepository;
import com.bentork.ev_system.repository.OrderItemRepository;
import com.bentork.ev_system.repository.OrderPaymentRepository;
import com.bentork.ev_system.repository.OrderRepository;
import com.bentork.ev_system.repository.ProductRepository;
import com.bentork.ev_system.repository.UserRepository;
import com.bentork.ev_system.service.interfaces.IUserNotificationService;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderServiceValidationTest {

    @Mock
    private OrderRepository orderRepository;
    @Mock
    private OrderItemRepository orderItemRepository;
    @Mock
    private OrderPaymentRepository orderPaymentRepository;
    @Mock
    private BatteryDataRepository batteryDataRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private ProductRepository productRepository;
    @Mock
    private IUserNotificationService userNotificationService;
    @Mock
    private OrderStockAllocationService orderStockAllocationService;

    private OrderService orderService;
    private User activeUser;

    @BeforeEach
    void setUp() {
        orderService = new OrderService(
                orderRepository,
                orderItemRepository,
                orderPaymentRepository,
                batteryDataRepository,
                userRepository,
                productRepository,
                userNotificationService,
                orderStockAllocationService);

        activeUser = new User();
        activeUser.setId(10L);
        activeUser.setName("Fleet Customer");
        activeUser.setEmail("customer@acme.com");
        activeUser.setMobile("9876543210");
        activeUser.setActive(true);
    }

    private CreateOrderDTO validDto() {
        OrderItemDTO item = new OrderItemDTO();
        item.setProductDetails("48V 30Ah Battery");
        item.setQuantity(3);

        CreateOrderDTO dto = new CreateOrderDTO();
        dto.setCustomerName("Acme Fleet");
        dto.setAssignedUserId(10L);
        dto.setPiNumber("PI-1001");
        dto.setOrderItems(List.of(item));
        dto.setMobileNumber("+91 9876543210");
        dto.setExpectedDeliveryDate("2026-12-30");
        dto.setTotalInvoiceAmount(150000.0);
        dto.setReceivedAmount(50000.0);
        dto.setPriority("high");
        return dto;
    }

    @Test
    @DisplayName("createOrder normalizes mobile, computes partial/paid status, and triggers production when paid")
    void testCreateOrder_ValidScenarios() {
        when(userRepository.findById(10L)).thenReturn(Optional.of(activeUser));
        when(orderRepository.save(any(Order.class))).thenAnswer(inv -> {
            Order o = inv.getArgument(0);
            o.setId(100L);
            return o;
        });

        OrderResponse partial = orderService.createOrder(validDto(), "sales@bentork.com");
        assertEquals("9876543210", partial.getMobileNumber());
        assertEquals(PaymentStatus.PARTIAL.getValue(), partial.getPaymentStatus());
        assertEquals(OrderStatus.SALES_REGISTERED.getValue(), partial.getOrderStatus());
        assertEquals(100000.0, partial.getPendingAmount());
        assertEquals(3, partial.getQuantity());

        // Full payment auto-triggers production
        CreateOrderDTO paidDto = validDto();
        paidDto.setReceivedAmount(150000.0);
        OrderResponse paid = orderService.createOrder(paidDto, "sales@bentork.com");
        assertEquals(PaymentStatus.PAID.getValue(), paid.getPaymentStatus());
        assertEquals(OrderStatus.IN_PRODUCTION.getValue(), paid.getOrderStatus());
        assertEquals(0.0, paid.getPendingAmount());
    }

    @Test
    @DisplayName("createOrder rejects invalid dates, warranty ranges, overpayment, and missing/inactive user")
    void testCreateOrder_BusinessValidationRejections() {
        // Invalid expectedDeliveryDate format
        CreateOrderDTO badDelivery = validDto();
        badDelivery.setExpectedDeliveryDate("30-12-2026");
        assertThrows(IllegalArgumentException.class,
                () -> orderService.createOrder(badDelivery, "sales@bentork.com"));

        // Missing user
        when(userRepository.findById(999L)).thenReturn(Optional.empty());
        CreateOrderDTO missingUser = validDto();
        missingUser.setAssignedUserId(999L);
        assertThrows(IllegalArgumentException.class,
                () -> orderService.createOrder(missingUser, "sales@bentork.com"));

        // Deactivated user
        User inactive = new User();
        inactive.setId(11L);
        inactive.setActive(false);
        when(userRepository.findById(11L)).thenReturn(Optional.of(inactive));
        CreateOrderDTO inactiveUserDto = validDto();
        inactiveUserDto.setAssignedUserId(11L);
        assertThrows(IllegalArgumentException.class,
                () -> orderService.createOrder(inactiveUserDto, "sales@bentork.com"));

        when(userRepository.findById(10L)).thenReturn(Optional.of(activeUser));

        // Received > total invoice
        CreateOrderDTO overpaid = validDto();
        overpaid.setReceivedAmount(200000.0);
        assertThrows(IllegalArgumentException.class,
                () -> orderService.createOrder(overpaid, "sales@bentork.com"));

        // Invalid order-level warrantyStartDate throws IllegalArgumentException (400), not DateTimeParseException (500)
        CreateOrderDTO badWarrantyDate = validDto();
        badWarrantyDate.setWarrantyStartDate("2026/12/01");
        assertThrows(IllegalArgumentException.class,
                () -> orderService.createOrder(badWarrantyDate, "sales@bentork.com"));

        // Invalid item-level warrantyEndDate throws IllegalArgumentException (400)
        CreateOrderDTO badItemWarrantyDate = validDto();
        badItemWarrantyDate.getOrderItems().get(0).setWarrantyEndDate("not-a-date");
        assertThrows(IllegalArgumentException.class,
                () -> orderService.createOrder(badItemWarrantyDate, "sales@bentork.com"));

        // warrantyEndDate before warrantyStartDate (order level)
        CreateOrderDTO invertedWarranty = validDto();
        invertedWarranty.setWarrantyStartDate(LocalDate.of(2027, 1, 10).toString());
        invertedWarranty.setWarrantyEndDate(LocalDate.of(2026, 12, 10).toString());
        assertThrows(IllegalArgumentException.class,
                () -> orderService.createOrder(invertedWarranty, "sales@bentork.com"));

        // warrantyEndDate before warrantyStartDate (item level)
        CreateOrderDTO invertedItemWarranty = validDto();
        invertedItemWarranty.getOrderItems().get(0).setWarrantyStartDate("2027-05-01");
        invertedItemWarranty.getOrderItems().get(0).setWarrantyEndDate("2027-04-01");
        assertThrows(IllegalArgumentException.class,
                () -> orderService.createOrder(invertedItemWarranty, "sales@bentork.com"));
    }
}
