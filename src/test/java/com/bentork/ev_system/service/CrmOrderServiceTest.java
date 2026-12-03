package com.bentork.ev_system.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.bentork.ev_system.dto.request.CreateOrderDTO;
import com.bentork.ev_system.dto.request.CrmRecordPaymentDTO;
import com.bentork.ev_system.dto.request.OrderItemDTO;
import com.bentork.ev_system.dto.response.CrmPaymentResponse;
import com.bentork.ev_system.enums.OrderStatus;
import com.bentork.ev_system.enums.PaymentStatus;
import com.bentork.ev_system.model.Order;
import com.bentork.ev_system.model.OrderPayment;
import com.bentork.ev_system.repository.OrderPaymentRepository;
import com.bentork.ev_system.repository.OrderRepository;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CrmOrderServiceTest {

    @Mock
    private OrderRepository orderRepository;
    @Mock
    private OrderPaymentRepository orderPaymentRepository;

    private CrmOrderService crmOrderService;
    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @BeforeEach
    void setUp() {
        crmOrderService = new CrmOrderService(orderRepository, orderPaymentRepository);
    }

    @Test
    @DisplayName("recordPayment persists paymentMethod, referenceNumber, and notes to OrderPayment and updates order status")
    void testRecordPayment_PersistsMethodReferenceAndNotes() {
        Order order = new Order();
        order.setId(50L);
        order.setOrderNumber("ORD-2026-0050");
        order.setTotalInvoiceAmount(100000.0);
        order.setReceivedAmount(20000.0);
        order.setPendingAmount(80000.0);
        order.setPaymentStatus(PaymentStatus.PARTIAL.getValue());
        order.setOrderStatus(OrderStatus.SALES_REGISTERED.getValue());

        when(orderRepository.findById(50L)).thenReturn(Optional.of(order));
        when(orderRepository.save(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));
        when(orderPaymentRepository.save(any(OrderPayment.class))).thenAnswer(inv -> {
            OrderPayment p = inv.getArgument(0);
            p.setId(701L);
            return p;
        });

        CrmRecordPaymentDTO dto = new CrmRecordPaymentDTO();
        dto.setAmount(80000.0);
        dto.setPaymentMethod("upi");
        dto.setReferenceNumber("UTR-99887766");
        dto.setNotes("Final balance cleared via UPI");

        CrmPaymentResponse resp = crmOrderService.recordPayment(50L, dto, "sales@bentork.com");

        ArgumentCaptor<OrderPayment> captor = ArgumentCaptor.forClass(OrderPayment.class);
        verify(orderPaymentRepository).save(captor.capture());

        OrderPayment persisted = captor.getValue();
        assertEquals("upi", persisted.getPaymentMethod());
        assertEquals("UTR-99887766", persisted.getReferenceNumber());
        assertEquals("Final balance cleared via UPI", persisted.getNotes());
        assertEquals(80000.0, persisted.getAmount());
        assertEquals("sales@bentork.com", persisted.getRecordedByAdminEmail());

        assertEquals(701L, resp.getPaymentId());
        assertEquals("upi", resp.getPaymentMethod());
        assertEquals("UTR-99887766", resp.getReferenceNumber());
        assertEquals("Final balance cleared via UPI", resp.getNotes());
        assertEquals(PaymentStatus.PAID.getValue(), order.getPaymentStatus());
        assertEquals(OrderStatus.IN_PRODUCTION.getValue(), order.getOrderStatus());
    }

    @Test
    @DisplayName("getPaymentsForOrder retrieves persisted payment history")
    void testGetPaymentsForOrder() {
        Order order = new Order();
        order.setId(50L);
        order.setOrderNumber("ORD-2026-0050");
        order.setTotalInvoiceAmount(100000.0);
        order.setReceivedAmount(50000.0);
        order.setPendingAmount(50000.0);
        order.setPaymentStatus(PaymentStatus.PARTIAL.getValue());

        OrderPayment p1 = new OrderPayment();
        p1.setId(1L);
        p1.setOrder(order);
        p1.setAmount(50000.0);
        p1.setPaymentMethod("bank_transfer");
        p1.setReferenceNumber("NEFT-123");
        p1.setNotes("Advance payment");
        p1.setRecordedByAdminEmail("sales@bentork.com");
        p1.setRecordedAt(LocalDateTime.now());

        when(orderRepository.findById(50L)).thenReturn(Optional.of(order));
        when(orderPaymentRepository.findByOrderIdOrderByRecordedAtDesc(50L)).thenReturn(List.of(p1));

        List<CrmPaymentResponse> history = crmOrderService.getPaymentsForOrder(50L);
        assertEquals(1, history.size());
        assertEquals("bank_transfer", history.get(0).getPaymentMethod());
        assertEquals("NEFT-123", history.get(0).getReferenceNumber());
        assertEquals("Advance payment", history.get(0).getNotes());
    }

    @Test
    @DisplayName("CreateOrderDTO accepts 10-digit and normalized +91/91 phone numbers from Opportunity auto-fill")
    void testCreateOrderDto_AcceptsNormalizedOpportunityPhone() {
        OrderItemDTO item = new OrderItemDTO();
        item.setProductDetails("48V 30Ah Battery");
        item.setQuantity(2);

        CreateOrderDTO dto = new CreateOrderDTO();
        dto.setCustomerName("Acme Fleet");
        dto.setAssignedUserId(1L);
        dto.setPiNumber("PI-100");
        dto.setOrderItems(List.of(item));
        dto.setExpectedDeliveryDate("2026-12-30");
        dto.setTotalInvoiceAmount(100000.0);
        dto.setPriority("high");

        dto.setMobileNumber("919876543210");
        Set<ConstraintViolation<CreateOrderDTO>> violations = validator.validate(dto);
        assertTrue(violations.isEmpty(), "Expected 91-prefixed 12-digit phone to pass validation");

        dto.setMobileNumber("+91 9876543210");
        assertTrue(validator.validate(dto).isEmpty(), "Expected +91 phone to pass validation");

        dto.setMobileNumber("12345");
        assertFalse(validator.validate(dto).isEmpty(), "Expected invalid short phone to fail validation");
    }
}
